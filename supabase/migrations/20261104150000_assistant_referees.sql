-- Assistant referees: another signed-in referee joins a match with a code and may log
-- goals, cards, substitutions, saves, penalty kicks and corrections (delete event) on it.
-- Assistants can NOT: change status/clock/added time/extra time, cancel, finish as draw, edit the match,
-- change the roster/lineup, delete the match or see/change the codes.

-- ---------- codes ----------
alter table public.match_secrets add column if not exists assistant_token text unique;

create or replace function public.gen_assistant_token() returns text
language plpgsql security definer set search_path = public as $$
declare chars text := 'ABCDEFGHJKMNPQRSTUVWXYZ23456789'; t text; i int;
begin
  loop
    t := '';
    for i in 1..6 loop t := t || substr(chars, 1 + floor(random() * length(chars))::int, 1); end loop;
    exit when not exists (select 1 from public.match_secrets where assistant_token = t or join_token = t);
  end loop;
  return t;
end $$;
revoke all on function public.gen_assistant_token() from public, anon, authenticated;

update public.match_secrets set assistant_token = public.gen_assistant_token() where assistant_token is null;

create or replace function public.create_match_secret() returns trigger
language plpgsql security definer set search_path = public as $$
begin
  insert into public.match_secrets (match_id, join_token, assistant_token)
  values (new.id, public.gen_join_token(), public.gen_assistant_token());
  return new;
end $$;

-- ---------- who assists which match ----------
create table if not exists public.match_assistants (
  match_id  uuid not null references public.matches(id) on delete cascade,
  user_id   uuid not null references public.profiles(id) on delete cascade,
  joined_at timestamptz not null default now(),
  primary key (match_id, user_id)
);
create index if not exists match_assistants_user on public.match_assistants(user_id);
alter table public.match_assistants enable row level security;
drop policy if exists "assistants read own" on public.match_assistants;
create policy "assistants read own" on public.match_assistants for select using (user_id = auth.uid());
drop policy if exists "owner reads assistants" on public.match_assistants;
create policy "owner reads assistants" on public.match_assistants for select
  using (exists (select 1 from public.matches m where m.id = match_id and m.referee_id = auth.uid()));
-- writes only through the functions below

create or replace function public.is_assistant(p_match uuid) returns boolean
language sql stable security definer set search_path = public as $$
  select exists (select 1 from public.match_assistants where match_id = p_match and user_id = auth.uid())
$$;
revoke all on function public.is_assistant(uuid) from public, anon;
grant execute on function public.is_assistant(uuid) to authenticated;

-- assistants may READ the match, its roster and its events (never write them directly)
do $$
declare t text;
begin
  execute 'drop policy if exists "matches assistant read" on public.matches';
  execute 'create policy "matches assistant read" on public.matches for select using (public.is_assistant(id))';
  foreach t in array array['players','goal_events','card_events','substitution_events','penalty_events','save_events']
  loop
    execute format('drop policy if exists "%1$s assistant read" on public.%1$s', t);
    execute format('create policy "%1$s assistant read" on public.%1$s for select using (public.is_assistant(match_id))', t);
  end loop;
end $$;

-- ---------- join / leave / remove / list / new code ----------
create or replace function public.join_as_assistant(p_code text) returns uuid
language plpgsql security definer set search_path = public as $$
declare m public.matches;
begin
  if auth.uid() is null then raise exception 'Log in to assist a match'; end if;
  select ma.* into m from public.match_secrets s join public.matches ma on ma.id = s.match_id
    where s.assistant_token = upper(trim(p_code));
  if not found then raise exception 'That assistant code is not valid'; end if;
  if m.referee_id = auth.uid() then raise exception 'You are the referee of this match'; end if;
  if m.status in ('FINISHED','CANCELLED') then raise exception 'This match is already over'; end if;
  insert into public.match_assistants (match_id, user_id) values (m.id, auth.uid()) on conflict do nothing;
  return m.id;
end $$;

create or replace function public.leave_assistant(p_match uuid) returns void
language sql security definer set search_path = public as $$
  delete from public.match_assistants where match_id = p_match and user_id = auth.uid();
$$;

create or replace function public.remove_assistant(p_match uuid, p_user uuid) returns void
language plpgsql security definer set search_path = public as $$
begin
  if not exists (select 1 from public.matches where id = p_match and referee_id = auth.uid()) and not public.is_admin() then
    raise exception 'Only the referee can remove an assistant';
  end if;
  delete from public.match_assistants where match_id = p_match and user_id = p_user;
end $$;

create or replace function public.list_assistants(p_match uuid)
returns table(user_id uuid, email text, joined_at timestamptz)
language plpgsql security definer set search_path = public as $$
begin
  if not exists (select 1 from public.matches where id = p_match and referee_id = auth.uid()) and not public.is_admin() then
    raise exception 'Only the referee can see the assistants';
  end if;
  return query select a.user_id, p.email, a.joined_at from public.match_assistants a
    join public.profiles p on p.id = a.user_id where a.match_id = p_match order by a.joined_at;
end $$;

-- A new code stops new people joining with the old one (current assistants stay until removed)
create or replace function public.new_assistant_code(p_match uuid) returns text
language plpgsql security definer set search_path = public as $$
declare t text;
begin
  if not exists (select 1 from public.matches where id = p_match and referee_id = auth.uid()) and not public.is_admin() then
    raise exception 'Only the referee can change the assistant code';
  end if;
  t := public.gen_assistant_token();
  update public.match_secrets set assistant_token = t where match_id = p_match;
  return t;
end $$;

create or replace function public.assistant_code(p_match uuid) returns text
language plpgsql security definer set search_path = public as $$
begin
  if not exists (select 1 from public.matches where id = p_match and referee_id = auth.uid()) and not public.is_admin() then
    raise exception 'Only the referee can see the assistant code';
  end if;
  return (select assistant_token from public.match_secrets where match_id = p_match);
end $$;

revoke all on function public.join_as_assistant(text), public.leave_assistant(uuid), public.remove_assistant(uuid,uuid),
  public.list_assistants(uuid), public.new_assistant_code(uuid), public.assistant_code(uuid) from public, anon;
grant execute on function public.join_as_assistant(text), public.leave_assistant(uuid), public.remove_assistant(uuid,uuid),
  public.list_assistants(uuid), public.new_assistant_code(uuid), public.assistant_code(uuid) to authenticated;

-- ---------- the one gate for every referee action: now knows who is allowed to do what ----------
-- SECURITY DEFINER so an assistant's allowed actions can write; the checks below replace the row-level rules.
create or replace function public.referee_op(
  p_op uuid, p_match uuid, p_kind text, p_args jsonb default '{}'::jsonb, p_at timestamptz default null
) returns text language plpgsql security definer set search_path = public as $$
declare a jsonb := coalesce(p_args, '{}'::jsonb); at_ts timestamptz; is_owner boolean;
begin
  if auth.uid() is null then raise exception 'Login required'; end if;

  is_owner := exists (select 1 from public.matches where id = p_match and referee_id = auth.uid()) or public.is_admin();
  if not is_owner then
    if not public.is_assistant(p_match) then raise exception 'Match not found or not yours'; end if;
    if p_kind not in ('goal','card','sub','save','penalty','delete_event') then
      raise exception 'Assistant referees can only log goals, cards, substitutions, saves and penalties';
    end if;
  end if;

  insert into public.referee_ops (op_id, match_id) values (p_op, p_match) on conflict (op_id) do nothing;
  if not found then return 'duplicate'; end if;          -- already applied: do nothing (safe retry)

  if p_at is not null then                                -- replay "as of" the moment of the tap (never in the future)
    at_ts := least(greatest(p_at, clock_timestamp() - interval '12 hours'), clock_timestamp());
    perform set_config('app.now_override', at_ts::text, true);
  end if;

  -- delete_event must stay inside this match
  if p_kind = 'delete_event' and not exists (
      select 1 from (
        select id, match_id from public.goal_events union all select id, match_id from public.card_events
        union all select id, match_id from public.substitution_events union all select id, match_id from public.penalty_events
        union all select id, match_id from public.save_events) e
      where e.id = (a->>'event')::uuid and e.match_id = p_match) then
    raise exception 'Event not found in this match';
  end if;

  case p_kind
    when 'set_status'       then perform public.set_match_status(p_match, (a->>'status')::match_status);
    when 'revert_status'    then perform public.revert_status(p_match);
    when 'cancel_match'     then perform public.cancel_match(p_match);
    when 'finish_as_draw'   then perform public.finish_as_draw(p_match);
    when 'set_clock'        then perform public.set_clock(p_match, (a->>'seconds')::bigint);
    when 'added_time'       then perform public.set_extra_time(p_match, (a->>'half')::int, (a->>'seconds')::bigint);
    when 'start_extra_time' then perform public.start_extra_time(p_match, (a->>'minutes')::int);
    when 'goal'             then perform public.add_goal(p_match, (a->>'side')::team_side, a->>'player_name',
                                  coalesce((a->>'own_goal')::boolean, false), nullif(a->>'player_id','')::uuid,
                                  nullif(a->>'assist_id','')::uuid, a->>'assist_name');
    when 'card'             then perform public.add_card(p_match, (a->>'side')::team_side, (a->>'card')::card_type,
                                  a->>'player_name', nullif(a->>'player_id','')::uuid);
    when 'sub'              then perform public.add_substitution(p_match, (a->>'side')::team_side, a->>'in', a->>'out',
                                  nullif(a->>'in_id','')::uuid, nullif(a->>'out_id','')::uuid);
    when 'save'             then perform public.add_save(p_match, (a->>'side')::team_side, nullif(a->>'player_id','')::uuid, a->>'player_name');
    when 'penalty'          then perform public.add_penalty_kick(p_match, (a->>'side')::team_side, (a->>'is_goal')::boolean, a->>'player_name');
    when 'delete_event'     then perform public.delete_event(a->>'kind', (a->>'event')::uuid);
    else raise exception 'Unknown operation %', p_kind;
  end case;
  return 'ok';
end $$;
revoke all on function public.referee_op(uuid, uuid, text, jsonb, timestamptz) from public, anon;
grant execute on function public.referee_op(uuid, uuid, text, jsonb, timestamptz) to authenticated;
