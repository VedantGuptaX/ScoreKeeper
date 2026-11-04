-- 3-day retention: a match (with all its players and events) is deleted permanently 3 days after it
-- finishes or is cancelled; a match that never finishes is deleted 3 days after it was created.

alter table public.matches add column if not exists expires_at timestamptz;
update public.matches set expires_at = created_at + interval '3 days' where expires_at is null;
alter table public.matches alter column expires_at set not null;
alter table public.matches alter column expires_at set default (now() + interval '3 days');
create index if not exists matches_expires_idx on public.matches (expires_at);

-- The clock restarts when the match is finished or cancelled (and when it is reopened, it keeps the later date).
create or replace function public.set_match_expiry() returns trigger language plpgsql as $$
begin
  if tg_op = 'INSERT' then
    new.expires_at := now() + interval '3 days';
  elsif new.status is distinct from old.status then
    if new.status in ('FINISHED','CANCELLED') then
      new.expires_at := now() + interval '3 days';
    end if;
  end if;
  return new;
end $$;
drop trigger if exists matches_expiry on public.matches;
create trigger matches_expiry before insert or update on public.matches
  for each row execute function public.set_match_expiry();

-- Permanent deletion. Players, events, secrets and snapshots go with the match (ON DELETE CASCADE).
create or replace function public.purge_expired_matches() returns int
language plpgsql security definer set search_path = public as $$
declare n int;
begin
  delete from public.matches where expires_at <= now();
  get diagnostics n = row_count;
  return n;
end $$;
revoke all on function public.purge_expired_matches() from public, anon, authenticated;

select cron.unschedule(jobid) from cron.job where jobname = 'purge-expired-matches';
select cron.schedule('purge-expired-matches', '*/15 * * * *', $$select public.purge_expired_matches()$$);

-- Viewers never see an expired match, even in the minutes before the next purge run; they also get the expiry date.
create or replace function public.viewer_matches(p_limit int default 200) returns setof jsonb
language sql stable security definer set search_path = public as $$
  select s.data || jsonb_build_object('expires_at', m.expires_at)
  from public.matches m
  join lateral (
    select data from public.match_snapshots
    where match_id = m.id and at <= clock_timestamp() - make_interval(secs => public.viewer_delay_seconds())
    order by at desc limit 1
  ) s on true
  where m.expires_at > now()
  order by m.created_at desc
  limit greatest(least(p_limit, 500), 1)
$$;

create or replace function public.viewer_match_detail(p_match uuid) returns jsonb
language plpgsql stable security definer set search_path = public as $$
declare cutoff timestamptz := clock_timestamp() - make_interval(secs => public.viewer_delay_seconds()); snap jsonb; exp timestamptz;
begin
  select expires_at into exp from public.matches where id = p_match;
  if exp is null or exp <= now() then return null; end if;
  select data into snap from public.match_snapshots where match_id = p_match and at <= cutoff order by at desc limit 1;
  if snap is null then return null; end if;
  return jsonb_build_object(
    'match',     snap || jsonb_build_object('expires_at', exp),
    'goals',     coalesce((select jsonb_agg(to_jsonb(g)) from public.goal_events g         where g.match_id = p_match and g.created_at <= cutoff), '[]'::jsonb),
    'cards',     coalesce((select jsonb_agg(to_jsonb(c)) from public.card_events c         where c.match_id = p_match and c.created_at <= cutoff), '[]'::jsonb),
    'subs',      coalesce((select jsonb_agg(to_jsonb(s)) from public.substitution_events s where s.match_id = p_match and s.created_at <= cutoff), '[]'::jsonb),
    'saves',     coalesce((select jsonb_agg(to_jsonb(v)) from public.save_events v         where v.match_id = p_match and v.created_at <= cutoff), '[]'::jsonb),
    'penalties', coalesce((select jsonb_agg(to_jsonb(p)) from public.penalty_events p      where p.match_id = p_match and p.created_at <= cutoff), '[]'::jsonb),
    'players',   coalesce((select jsonb_agg(to_jsonb(pl)) from public.players pl           where pl.match_id = p_match), '[]'::jsonb)
  );
end $$;
grant execute on function public.viewer_matches(int), public.viewer_match_detail(uuid) to anon, authenticated;
