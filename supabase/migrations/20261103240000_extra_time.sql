-- Extra time: after a level full time the referee can play two extra periods (x + x minutes, default 15 + 15).
-- If it is still level afterwards the match goes straight to a penalty shoot-out.
--   period 1 = first half, 2 = second half, 3 = extra time 1st half, 4 = extra time 2nd half.
-- Extra-time clock: continues from the end of regulation (e.g. 90:00 -> 105:00 -> 120:00).
-- Also: added (stoppage) time is limited to 0-15 minutes.

alter table public.matches
  add column if not exists extra_time_minutes int not null default 0;
alter table public.matches drop constraint if exists matches_extra_time_range;
alter table public.matches add constraint matches_extra_time_range check (extra_time_minutes between 0 and 30);

-- Which period an event happened in (extra-time clock times overlap with regulation stoppage time).
alter table public.goal_events         add column if not exists period smallint not null default 1;
alter table public.card_events         add column if not exists period smallint not null default 1;
alter table public.substitution_events add column if not exists period smallint not null default 1;
alter table public.save_events         add column if not exists period smallint not null default 1;
update public.goal_events e         set period = case when e.match_time_seconds >= m.total_duration_minutes * 30 then 2 else 1 end from public.matches m where m.id = e.match_id;
update public.card_events e         set period = case when e.match_time_seconds >= m.total_duration_minutes * 30 then 2 else 1 end from public.matches m where m.id = e.match_id;
update public.substitution_events e set period = case when e.match_time_seconds >= m.total_duration_minutes * 30 then 2 else 1 end from public.matches m where m.id = e.match_id;
update public.save_events e         set period = case when e.match_time_seconds >= m.total_duration_minutes * 30 then 2 else 1 end from public.matches m where m.id = e.match_id;

-- ---------- added time: 0-15 minutes ----------
create or replace function public.set_extra_time(p_match uuid, p_half int, p_seconds bigint)
returns public.matches language plpgsql as $$
declare m public.matches;
begin
  m := public._owned_match(p_match);
  if p_seconds < 0 or p_seconds > 900 then raise exception 'Added time must be between 0 and 15 minutes'; end if;
  if p_half = 1 then
    update public.matches set halftime_extra_time_seconds = p_seconds where id = p_match returning * into m;
  else
    update public.matches set fulltime_extra_time_seconds = p_seconds where id = p_match returning * into m;
  end if;
  return m;
end $$;

-- ---------- start extra time (from a level full time) ----------
create or replace function public.start_extra_time(p_match uuid, p_minutes int) returns public.matches
language plpgsql as $$
declare m public.matches;
begin
  m := public._owned_match(p_match);
  if m.status <> 'FULLTIME_REGULAR' then raise exception 'Extra time can only follow full time'; end if;
  if m.team_a_score <> m.team_b_score then raise exception 'Extra time is only played when the match is level'; end if;
  if p_minutes is null or p_minutes < 1 or p_minutes > 30 then raise exception 'Extra time must be 1 to 30 minutes per half'; end if;
  update public.matches set status = 'LIVE', period = 3, extra_time_minutes = p_minutes,
    current_time_seconds = total_duration_minutes * 60, clock_running = true, clock_started_at = now()
  where id = p_match returning * into m;
  return m;
end $$;

-- ---------- phases ----------
create or replace function public.set_match_status(p_match uuid, p_status match_status)
returns public.matches language plpgsql as $$
declare m public.matches; elapsed bigint; st record;
begin
  m := public._owned_match(p_match);
  if not ((m.status::text, p_status::text) in (
      ('UPCOMING','LIVE'), ('LIVE','HALFTIME'), ('HALFTIME','LIVE'),
      ('LIVE','FULLTIME_REGULAR'), ('FULLTIME_REGULAR','PENALTY_SHOOTOUT'), ('FULLTIME_REGULAR','FINISHED'),
      ('LIVE','FULLTIME_EXTRA'), ('FULLTIME_EXTRA','PENALTY_SHOOTOUT'), ('FULLTIME_EXTRA','FINISHED'),
      ('PENALTY_SHOOTOUT','FINISHED'), ('LIVE','FINISHED'))) then
    raise exception 'Invalid status change: % -> %', m.status, p_status;
  end if;
  if p_status = 'HALFTIME' and m.period not in (1, 3) then raise exception 'Half time can only follow a first period'; end if;
  if p_status = 'FULLTIME_REGULAR' and m.period > 2 then raise exception 'Regular time is already over'; end if;
  if p_status = 'FULLTIME_EXTRA' and m.period <> 4 then raise exception 'Extra time has not been played'; end if;
  if p_status = 'PENALTY_SHOOTOUT' and m.team_a_score <> m.team_b_score then
    raise exception 'Penalties are only played when the match ends in a draw';
  end if;
  if m.status = 'PENALTY_SHOOTOUT' and p_status = 'FINISHED' then
    select * into st from public.shootout_state(p_match);
    if not st.decided then raise exception 'The shoot-out is not decided yet. Keep kicking, or end the match as a draw.'; end if;
  end if;

  elapsed := case when m.clock_running then extract(epoch from now() - m.clock_started_at)::bigint else 0 end;

  if p_status = 'LIVE' then
    update public.matches set
      status = 'LIVE',
      period = case when m.status = 'UPCOMING' then 1 when m.period = 3 then 4 else 2 end,
      current_time_seconds = case
        when m.status = 'UPCOMING' then 0
        when m.period = 3 then greatest(m.current_time_seconds, m.total_duration_minutes * 60 + m.extra_time_minutes * 60)  -- 2nd extra-time half
        else greatest(m.current_time_seconds, m.total_duration_minutes * 30) end,                                          -- 2nd half
      clock_running = true, clock_started_at = now()
    where id = p_match returning * into m;
  else
    update public.matches set status = p_status, current_time_seconds = m.current_time_seconds + elapsed,
      clock_running = false, clock_started_at = null
    where id = p_match returning * into m;
    -- Still level after extra time: straight to penalties
    if p_status = 'FULLTIME_EXTRA' and m.team_a_score = m.team_b_score then
      update public.matches set status = 'PENALTY_SHOOTOUT' where id = p_match returning * into m;
    end if;
  end if;
  return m;
end $$;

create or replace function public.revert_status(p_match uuid) returns public.matches language plpgsql as $$
declare m public.matches; elapsed bigint;
begin
  m := public._owned_match(p_match);
  elapsed := case when m.clock_running then extract(epoch from now() - m.clock_started_at)::bigint else 0 end;
  if m.status = 'CANCELLED' then
    update public.matches set status='UPCOMING' where id=p_match returning * into m;
  elsif m.status = 'LIVE' and m.period = 1 then
    update public.matches set status='UPCOMING', period=0, current_time_seconds=0, clock_running=false, clock_started_at=null
      where id=p_match returning * into m;
  elsif m.status = 'LIVE' and m.period = 2 then
    update public.matches set status='HALFTIME', current_time_seconds = m.current_time_seconds + elapsed, clock_running=false, clock_started_at=null
      where id=p_match returning * into m;
  elsif m.status = 'LIVE' and m.period = 3 then      -- undo the start of extra time
    update public.matches set status='FULLTIME_REGULAR', period=2, extra_time_minutes=0, current_time_seconds = total_duration_minutes * 60,
      clock_running=false, clock_started_at=null where id=p_match returning * into m;
  elsif m.status = 'LIVE' and m.period = 4 then      -- back to the extra-time interval
    update public.matches set status='HALFTIME', period=3, current_time_seconds = m.current_time_seconds + elapsed, clock_running=false, clock_started_at=null
      where id=p_match returning * into m;
  elsif m.status = 'HALFTIME' then                   -- resume the same period
    update public.matches set status='LIVE', clock_running=true, clock_started_at=now() where id=p_match returning * into m;
  elsif m.status = 'FULLTIME_REGULAR' then
    update public.matches set status='LIVE', period=2, clock_running=true, clock_started_at=now() where id=p_match returning * into m;
  elsif m.status = 'FULLTIME_EXTRA' then
    update public.matches set status='LIVE', period=4, clock_running=true, clock_started_at=now() where id=p_match returning * into m;
  elsif m.status = 'PENALTY_SHOOTOUT' then
    update public.matches set status = case when extra_time_minutes > 0 then 'FULLTIME_EXTRA'::match_status else 'FULLTIME_REGULAR'::match_status end
      where id=p_match returning * into m;
  elsif m.status = 'FINISHED' then
    update public.matches set status = case
        when penalty_shootout_total_shots > 0 then 'PENALTY_SHOOTOUT'::match_status
        when extra_time_minutes > 0 then 'FULLTIME_EXTRA'::match_status
        else 'FULLTIME_REGULAR'::match_status end
      where id=p_match returning * into m;
  else
    raise exception 'Nothing to revert';
  end if;
  return m;
end $$;

-- ---------- events remember their period (and keep every earlier rule) ----------
create or replace function public.add_goal(
  p_match uuid, p_side team_side, p_player_name text default null, p_own_goal boolean default false,
  p_player_id uuid default null, p_assist_id uuid default null, p_assist_name text default null
) returns public.goal_events language plpgsql as $$
declare m public.matches; ev public.goal_events; scorer_side team_side;
begin
  m := public._owned_match(p_match);
  if m.status <> 'LIVE' then raise exception 'Goals can only be scored while the match is live'; end if;
  scorer_side := case when p_own_goal then (case when p_side = 'A' then 'B' else 'A' end)::team_side else p_side end;
  if public.is_sent_off(p_match, scorer_side, p_player_id, p_player_name) then
    raise exception '% has been sent off and cannot score', coalesce(p_player_name, 'This player');
  end if;
  if not p_own_goal and public.is_sent_off(p_match, p_side, p_assist_id, p_assist_name) then
    raise exception '% has been sent off and cannot assist', coalesce(p_assist_name, 'This player');
  end if;
  insert into public.goal_events (match_id, side, scorer_player_id, player_name, is_own_goal, assist_player_id, assist_name, match_time_seconds, period)
  values (p_match, p_side, p_player_id, p_player_name, p_own_goal, p_assist_id, p_assist_name, public.match_elapsed(m), m.period)
  returning * into ev;
  if p_side = 'A' then update public.matches set team_a_score = team_a_score + 1 where id = p_match;
  else update public.matches set team_b_score = team_b_score + 1 where id = p_match; end if;
  return ev;
end $$;

create or replace function public.add_card(
  p_match uuid, p_side team_side, p_card card_type, p_player_name text default null, p_player_id uuid default null
) returns public.card_events language plpgsql as $$
declare m public.matches; ev public.card_events; prior int := 0;
begin
  m := public._owned_match(p_match);
  if m.status not in ('LIVE','HALFTIME','FULLTIME_REGULAR','FULLTIME_EXTRA') then raise exception 'Cards can only be shown during the match'; end if;
  if public.is_sent_off(p_match, p_side, p_player_id, p_player_name) then
    raise exception '% has already been sent off and cannot receive another card', coalesce(p_player_name, 'This player');
  end if;
  insert into public.card_events (match_id, side, card_type, player_receiver_id, player_name, match_time_seconds, period)
  values (p_match, p_side, p_card, p_player_id, p_player_name, public.match_elapsed(m), m.period) returning * into ev;
  if p_card = 'YELLOW' and (p_player_id is not null or p_player_name is not null) then
    select count(*) into prior from public.card_events
      where match_id = p_match and side = p_side and card_type = 'YELLOW' and not is_second_yellow
        and ((p_player_id is not null and player_receiver_id = p_player_id)
          or (p_player_id is null and player_name = p_player_name));
    if prior >= 2 then
      insert into public.card_events (match_id, side, card_type, player_receiver_id, player_name, match_time_seconds, is_second_yellow, period)
      values (p_match, p_side, 'RED', p_player_id, p_player_name, public.match_elapsed(m), true, m.period);
    end if;
  end if;
  return ev;
end $$;

create or replace function public.add_substitution(
  p_match uuid, p_side team_side, p_in text, p_out text, p_in_id uuid default null, p_out_id uuid default null
) returns public.substitution_events language plpgsql as $$
declare m public.matches; ev public.substitution_events;
begin
  m := public._owned_match(p_match);
  if m.status not in ('LIVE','HALFTIME') then raise exception 'Substitutions only during play or at half time'; end if;
  if public.is_sent_off(p_match, p_side, p_out_id, p_out) then
    raise exception '% has been sent off and cannot be substituted', coalesce(p_out, 'This player');
  end if;
  if public.is_sent_off(p_match, p_side, p_in_id, p_in) then
    raise exception '% has been sent off and cannot come on', coalesce(p_in, 'This player');
  end if;
  insert into public.substitution_events (match_id, side, player_in_id, player_out_id, player_in_name, player_out_name, match_time_seconds, period)
  values (p_match, p_side, p_in_id, p_out_id, p_in, p_out, public.match_elapsed(m), m.period) returning * into ev;
  return ev;
end $$;

create or replace function public.add_save(p_match uuid, p_side team_side, p_player_id uuid default null, p_player_name text default null)
returns public.save_events language plpgsql as $$
declare m public.matches; ev public.save_events;
begin
  m := public._owned_match(p_match);
  if m.status <> 'LIVE' then raise exception 'Saves can only be recorded while the match is live'; end if;
  if public.is_sent_off(p_match, p_side, p_player_id, p_player_name) then
    raise exception '% has been sent off and cannot make a save', coalesce(p_player_name, 'This player');
  end if;
  insert into public.save_events (match_id, side, player_id, player_name, match_time_seconds, period)
  values (p_match, p_side, p_player_id, p_player_name, public.match_elapsed(m), m.period) returning * into ev;
  return ev;
end $$;

grant execute on all functions in schema public to authenticated;
grant execute on function public.match_elapsed(public.matches) to anon;
