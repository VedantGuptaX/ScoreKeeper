-- Referee API: match clock, rules enforcement and atomic actions as Postgres functions (RPC).
-- Functions are SECURITY INVOKER, so the existing RLS policies guarantee that only the
-- referee who owns a match can change it. Viewers (anon) can only read.

-- ---------- Extra columns ----------
alter table public.matches
  add column if not exists period smallint not null default 0,          -- 0 not started, 1 first half, 2 second half
  add column if not exists clock_running boolean not null default false,
  add column if not exists clock_started_at timestamptz,                -- viewers derive the live minute from this
  add column if not exists max_substitutions int not null default 5;

alter table public.goal_events
  add column if not exists player_name text,
  add column if not exists is_own_goal boolean not null default false;
alter table public.card_events
  add column if not exists player_name text,
  add column if not exists is_second_yellow boolean not null default false;
alter table public.substitution_events
  add column if not exists player_in_name text,
  add column if not exists player_out_name text;
alter table public.penalty_events
  add column if not exists player_name text;

-- ---------- Helpers ----------
-- Elapsed match seconds right now (frozen base + running clock).
create or replace function public.match_elapsed(m public.matches) returns bigint
language sql stable as $$
  select m.current_time_seconds
       + case when m.clock_running then extract(epoch from now() - m.clock_started_at)::bigint else 0 end
$$;

create or replace function public._owned_match(p_match uuid) returns public.matches
language plpgsql as $$
declare m public.matches;
begin
  select * into m from public.matches where id = p_match for update;
  if not found then raise exception 'Match not found or not yours'; end if;
  return m;
end $$;

-- ---------- Host a match ----------
create or replace function public.host_match(
  p_name text, p_location text, p_duration int, p_team_a text, p_team_b text, p_max_subs int default 5
) returns uuid language plpgsql as $$
declare new_id uuid;
begin
  if auth.uid() is null then raise exception 'Login required'; end if;
  insert into public.matches (match_name, location, total_duration_minutes, team_a_name, team_b_name, max_substitutions)
  values (p_name, coalesce(p_location, ''), p_duration, p_team_a, p_team_b, p_max_subs)
  returning id into new_id;
  return new_id;
end $$;

-- ---------- Match lifecycle (kick-off, half time, 2nd half, full time, penalties, finish) ----------
create or replace function public.set_match_status(p_match uuid, p_status match_status)
returns public.matches language plpgsql as $$
declare m public.matches; elapsed bigint;
begin
  m := public._owned_match(p_match);
  if not ((m.status::text, p_status::text) in (
      ('UPCOMING','LIVE'), ('LIVE','HALFTIME'), ('HALFTIME','LIVE'),
      ('LIVE','FULLTIME_REGULAR'), ('FULLTIME_REGULAR','PENALTY_SHOOTOUT'),
      ('FULLTIME_REGULAR','FINISHED'), ('PENALTY_SHOOTOUT','FINISHED'), ('LIVE','FINISHED'))) then
    raise exception 'Invalid status change: % -> %', m.status, p_status;
  end if;

  elapsed := case when m.clock_running then extract(epoch from now() - m.clock_started_at)::bigint else 0 end;

  if p_status = 'LIVE' then
    update public.matches set
      status = 'LIVE',
      period = case when m.status = 'UPCOMING' then 1 else 2 end,
      -- second half restarts the clock at half of regulation time
      current_time_seconds = case when m.status = 'UPCOMING' then 0
                                  else greatest(m.current_time_seconds, m.total_duration_minutes * 30) end,
      clock_running = true, clock_started_at = now()
    where id = p_match returning * into m;
  else
    update public.matches set
      status = p_status,
      current_time_seconds = m.current_time_seconds + elapsed,
      clock_running = false, clock_started_at = null
    where id = p_match returning * into m;
  end if;
  return m;
end $$;

-- Added / stoppage time announced by the referee. p_half: 1 = first half, 2 = second half.
create or replace function public.set_extra_time(p_match uuid, p_half int, p_seconds bigint)
returns public.matches language plpgsql as $$
declare m public.matches;
begin
  m := public._owned_match(p_match);
  if p_half = 1 then
    update public.matches set halftime_extra_time_seconds = p_seconds where id = p_match returning * into m;
  else
    update public.matches set fulltime_extra_time_seconds = p_seconds where id = p_match returning * into m;
  end if;
  return m;
end $$;

-- ---------- Goals ----------
-- p_side = the team that is CREDITED with the goal (for an own goal, the opponent of the scorer).
create or replace function public.add_goal(
  p_match uuid, p_side team_side, p_player_name text default null, p_own_goal boolean default false
) returns public.goal_events language plpgsql as $$
declare m public.matches; ev public.goal_events;
begin
  m := public._owned_match(p_match);
  if m.status <> 'LIVE' then raise exception 'Goals can only be scored while the match is live'; end if;
  insert into public.goal_events (match_id, side, player_name, is_own_goal, match_time_seconds)
  values (p_match, p_side, p_player_name, p_own_goal, public.match_elapsed(m)) returning * into ev;
  if p_side = 'A' then update public.matches set team_a_score = team_a_score + 1 where id = p_match;
  else update public.matches set team_b_score = team_b_score + 1 where id = p_match; end if;
  return ev;
end $$;

-- Disallowed goal / correction (VAR, mistaken tap).
create or replace function public.delete_goal(p_event uuid) returns void language plpgsql as $$
declare ev public.goal_events;
begin
  select * into ev from public.goal_events where id = p_event;
  if not found then raise exception 'Goal not found'; end if;
  perform public._owned_match(ev.match_id);
  delete from public.goal_events where id = p_event;
  if ev.side = 'A' then update public.matches set team_a_score = greatest(team_a_score - 1, 0) where id = ev.match_id;
  else update public.matches set team_b_score = greatest(team_b_score - 1, 0) where id = ev.match_id; end if;
end $$;

-- ---------- Cards (second yellow automatically becomes a red) ----------
create or replace function public.add_card(
  p_match uuid, p_side team_side, p_card card_type, p_player_name text default null
) returns public.card_events language plpgsql as $$
declare m public.matches; ev public.card_events; prior_yellows int := 0;
begin
  m := public._owned_match(p_match);
  if m.status not in ('LIVE','HALFTIME','FULLTIME_REGULAR') then
    raise exception 'Cards can only be shown during the match';
  end if;
  insert into public.card_events (match_id, side, card_type, player_name, match_time_seconds)
  values (p_match, p_side, p_card, p_player_name, public.match_elapsed(m)) returning * into ev;

  if p_card = 'YELLOW' and p_player_name is not null then
    select count(*) into prior_yellows from public.card_events
      where match_id = p_match and side = p_side and player_name = p_player_name and card_type = 'YELLOW';
    if prior_yellows >= 2 then
      insert into public.card_events (match_id, side, card_type, player_name, match_time_seconds, is_second_yellow)
      values (p_match, p_side, 'RED', p_player_name, public.match_elapsed(m), true);
    end if;
  end if;
  return ev;
end $$;

-- ---------- Substitutions (limited per team) ----------
create or replace function public.add_substitution(
  p_match uuid, p_side team_side, p_in text, p_out text
) returns public.substitution_events language plpgsql as $$
declare m public.matches; ev public.substitution_events; used int;
begin
  m := public._owned_match(p_match);
  if m.status not in ('LIVE','HALFTIME') then raise exception 'Substitutions only during play or at half time'; end if;
  select count(*) into used from public.substitution_events where match_id = p_match and side = p_side;
  if used >= m.max_substitutions then
    raise exception 'Substitution limit (%) reached for this team', m.max_substitutions;
  end if;
  insert into public.substitution_events (match_id, side, player_in_name, player_out_name, match_time_seconds)
  values (p_match, p_side, p_in, p_out, public.match_elapsed(m)) returning * into ev;
  return ev;
end $$;

-- ---------- Penalty shoot-out ----------
create or replace function public.add_penalty_kick(
  p_match uuid, p_side team_side, p_is_goal boolean, p_player_name text default null
) returns public.penalty_events language plpgsql as $$
declare m public.matches; ev public.penalty_events; shot int; a int; b int;
begin
  m := public._owned_match(p_match);
  if m.status <> 'PENALTY_SHOOTOUT' then raise exception 'Match is not in a penalty shoot-out'; end if;
  select count(*) + 1 into shot from public.penalty_events where match_id = p_match and side = p_side;
  insert into public.penalty_events (match_id, side, is_goal, player_name, penalty_shot_number)
  values (p_match, p_side, p_is_goal, p_player_name, shot) returning * into ev;

  if p_is_goal then
    if p_side = 'A' then update public.matches set team_a_penalty_score = team_a_penalty_score + 1 where id = p_match;
    else update public.matches set team_b_penalty_score = team_b_penalty_score + 1 where id = p_match; end if;
  end if;
  select count(*) into a from public.penalty_events where match_id = p_match and side = 'A';
  select count(*) into b from public.penalty_events where match_id = p_match and side = 'B';
  update public.matches set current_penalty_round = greatest(a, b), penalty_shootout_total_shots = a + b
    where id = p_match;
  return ev;
end $$;

grant execute on all functions in schema public to authenticated;
grant execute on function public.match_elapsed(public.matches) to anon;
