-- Viewers see matches 30 seconds behind the referee (gives the referee time to revert a mistaken tap, and
-- stops the public feed from being ahead of the pitch). Enforced on the server:
--   * every change to a match is recorded as a timestamped snapshot,
--   * viewers read only through viewer_* functions, which return the state as it was 30 s ago,
--   * the live tables are no longer publicly readable (referee owner + admin still read them live).

create table if not exists public.match_snapshots (
  id       bigserial primary key,
  match_id uuid not null references public.matches(id) on delete cascade,
  at       timestamptz not null default clock_timestamp(),
  data     jsonb not null
);
create index if not exists match_snapshots_lookup on public.match_snapshots (match_id, at desc);
alter table public.match_snapshots enable row level security;     -- no policies: only the definer functions below can read it

create or replace function public.record_match_snapshot() returns trigger
language plpgsql security definer set search_path = public as $$
begin
  insert into public.match_snapshots (match_id, data) values (new.id, to_jsonb(new));
  return new;
end $$;
drop trigger if exists matches_snapshot on public.matches;
create trigger matches_snapshot after insert or update on public.matches
  for each row execute function public.record_match_snapshot();

-- Matches that already exist are treated as old enough to be visible right away.
insert into public.match_snapshots (match_id, at, data)
  select m.id, now() - interval '1 hour', to_jsonb(m) from public.matches m
  where not exists (select 1 from public.match_snapshots s where s.match_id = m.id);

-- ---------- viewer functions (callable by anyone) ----------
create or replace function public.viewer_delay_seconds() returns int language sql immutable as $$ select 30 $$;

create or replace function public.viewer_matches(p_limit int default 200) returns setof jsonb
language sql stable security definer set search_path = public as $$
  select s.data
  from public.matches m
  join lateral (
    select data from public.match_snapshots
    where match_id = m.id and at <= clock_timestamp() - make_interval(secs => public.viewer_delay_seconds())
    order by at desc limit 1
  ) s on true
  order by m.created_at desc
  limit greatest(least(p_limit, 500), 1)
$$;

create or replace function public.viewer_match_detail(p_match uuid) returns jsonb
language plpgsql stable security definer set search_path = public as $$
declare cutoff timestamptz := clock_timestamp() - make_interval(secs => public.viewer_delay_seconds()); snap jsonb;
begin
  select data into snap from public.match_snapshots where match_id = p_match and at <= cutoff order by at desc limit 1;
  if snap is null then return null; end if;
  return jsonb_build_object(
    'match',     snap,
    'goals',     coalesce((select jsonb_agg(to_jsonb(g)) from public.goal_events g         where g.match_id = p_match and g.created_at <= cutoff), '[]'::jsonb),
    'cards',     coalesce((select jsonb_agg(to_jsonb(c)) from public.card_events c         where c.match_id = p_match and c.created_at <= cutoff), '[]'::jsonb),
    'subs',      coalesce((select jsonb_agg(to_jsonb(s)) from public.substitution_events s where s.match_id = p_match and s.created_at <= cutoff), '[]'::jsonb),
    'saves',     coalesce((select jsonb_agg(to_jsonb(v)) from public.save_events v         where v.match_id = p_match and v.created_at <= cutoff), '[]'::jsonb),
    'penalties', coalesce((select jsonb_agg(to_jsonb(p)) from public.penalty_events p      where p.match_id = p_match and p.created_at <= cutoff), '[]'::jsonb),
    'players',   coalesce((select jsonb_agg(to_jsonb(pl)) from public.players pl           where pl.match_id = p_match), '[]'::jsonb)
  );
end $$;
grant execute on function public.viewer_delay_seconds(), public.viewer_matches(int), public.viewer_match_detail(uuid) to anon, authenticated;

-- ---------- close the live tables to the public ----------
drop policy if exists "matches public read"             on public.matches;
drop policy if exists "players public read"             on public.players;
drop policy if exists "goal_events public read"         on public.goal_events;
drop policy if exists "card_events public read"         on public.card_events;
drop policy if exists "substitution_events public read" on public.substitution_events;
drop policy if exists "penalty_events public read"      on public.penalty_events;
drop policy if exists "save_events public read"         on public.save_events;

drop policy if exists "matches owner read" on public.matches;
create policy "matches owner read" on public.matches for select using (referee_id = auth.uid());
-- (child tables: the existing "<table> referee write" policy is FOR ALL, so owners still read them; admins have their own policy)
