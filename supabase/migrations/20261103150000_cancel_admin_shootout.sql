-- 1) Cancel an upcoming match (kept visible as "Cancelled"; can be reinstated or deleted).
create or replace function public.cancel_match(p_match uuid) returns public.matches language plpgsql as $$
declare m public.matches;
begin
  m := public._owned_match(p_match);
  if m.status <> 'UPCOMING' then raise exception 'Only a match that has not started can be cancelled'; end if;
  update public.matches set status = 'CANCELLED' where id = p_match returning * into m;
  return m;
end $$;

-- 2) Admin role: can see and manage every match (for testing and support).
alter table public.profiles add column if not exists is_admin boolean not null default false;
create or replace function public.is_admin() returns boolean language sql stable security definer set search_path = public as $$
  select coalesce((select is_admin from public.profiles where id = auth.uid()), false)
$$;
grant execute on function public.is_admin() to anon, authenticated;

drop policy if exists "admin all matches" on public.matches;
create policy "admin all matches" on public.matches for all using (public.is_admin()) with check (public.is_admin());
do $$
declare t text;
begin
  foreach t in array array['players','goal_events','card_events','substitution_events','penalty_events','save_events']
  loop
    execute format('drop policy if exists "%1$s admin all" on public.%1$s', t);
    execute format('create policy "%1$s admin all" on public.%1$s for all using (public.is_admin()) with check (public.is_admin())', t);
  end loop;
end $$;
drop policy if exists "admin reads join tokens" on public.match_secrets;
create policy "admin reads join tokens" on public.match_secrets for select using (public.is_admin());

-- 3) Penalty shoot-out rules (5 kicks each, early finish when one side cannot catch up, then sudden death).
create or replace function public.shootout_state(p_match uuid)
returns table (next_side team_side, a_taken int, b_taken int, a_goals int, b_goals int, decided boolean, winner team_side)
language plpgsql stable as $$
declare at int; bt int; ag int; bg int; remA int; remB int; dec boolean := false; win team_side;
begin
  select count(*) filter (where side='A'), count(*) filter (where side='B'),
         count(*) filter (where side='A' and is_goal), count(*) filter (where side='B' and is_goal)
    into at, bt, ag, bg from public.penalty_events where match_id = p_match;
  remA := greatest(5 - at, 0); remB := greatest(5 - bt, 0);
  if at <= 5 and bt <= 5 and not (at = 5 and bt = 5 and ag = bg) then
    if ag > bg + remB then dec := true; win := 'A';
    elsif bg > ag + remA then dec := true; win := 'B'; end if;
  elsif at = bt and ag <> bg then            -- sudden death: decided after a complete round
    dec := true; win := case when ag > bg then 'A' else 'B' end;
  end if;
  return query select (case when at <= bt then 'A' else 'B' end)::team_side, at, bt, ag, bg, dec, win;
end $$;

create or replace function public.add_penalty_kick(
  p_match uuid, p_side team_side, p_is_goal boolean, p_player_name text default null
) returns public.penalty_events language plpgsql as $$
declare m public.matches; ev public.penalty_events; st record; shot int; a int; b int;
begin
  m := public._owned_match(p_match);
  if m.status <> 'PENALTY_SHOOTOUT' then raise exception 'Match is not in a penalty shoot-out'; end if;
  select * into st from public.shootout_state(p_match);
  if st.decided then raise exception 'The shoot-out is already decided'; end if;
  if st.next_side <> p_side then raise exception 'It is the other team''s turn to kick'; end if;
  select count(*) + 1 into shot from public.penalty_events where match_id = p_match and side = p_side;
  insert into public.penalty_events (match_id, side, is_goal, player_name, penalty_shot_number)
  values (p_match, p_side, p_is_goal, p_player_name, shot) returning * into ev;
  select count(*) filter (where side='A' and is_goal), count(*) filter (where side='B' and is_goal),
         count(*) filter (where side='A'), count(*) filter (where side='B')
    into a, b, shot, st.b_taken from public.penalty_events where match_id = p_match;
  update public.matches set team_a_penalty_score = a, team_b_penalty_score = b,
    penalty_shootout_total_shots = (select count(*) from public.penalty_events where match_id = p_match),
    current_penalty_round = greatest(shot, st.b_taken)
  where id = p_match;
  return ev;
end $$;

-- Full time: penalties are only for a drawn match; finishing a shoot-out needs a decided result.
create or replace function public.set_match_status(p_match uuid, p_status match_status)
returns public.matches language plpgsql as $$
declare m public.matches; elapsed bigint; st record;
begin
  m := public._owned_match(p_match);
  if not ((m.status::text, p_status::text) in (
      ('UPCOMING','LIVE'), ('LIVE','HALFTIME'), ('HALFTIME','LIVE'),
      ('LIVE','FULLTIME_REGULAR'), ('FULLTIME_REGULAR','PENALTY_SHOOTOUT'),
      ('FULLTIME_REGULAR','FINISHED'), ('PENALTY_SHOOTOUT','FINISHED'), ('LIVE','FINISHED'))) then
    raise exception 'Invalid status change: % -> %', m.status, p_status;
  end if;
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
      period = case when m.status = 'UPCOMING' then 1 else 2 end,
      current_time_seconds = case when m.status = 'UPCOMING' then 0 else greatest(m.current_time_seconds, m.total_duration_minutes * 30) end,
      clock_running = true, clock_started_at = now()
    where id = p_match returning * into m;
  else
    update public.matches set status = p_status, current_time_seconds = m.current_time_seconds + elapsed,
      clock_running = false, clock_started_at = null
    where id = p_match returning * into m;
  end if;
  return m;
end $$;

-- "Force end in a draw": used when penalties were started by mistake. Kicks are discarded.
create or replace function public.finish_as_draw(p_match uuid) returns public.matches language plpgsql as $$
declare m public.matches;
begin
  m := public._owned_match(p_match);
  if m.status <> 'PENALTY_SHOOTOUT' then raise exception 'Only a shoot-out can be ended as a draw'; end if;
  delete from public.penalty_events where match_id = p_match;
  update public.matches set status = 'FINISHED', team_a_penalty_score = 0, team_b_penalty_score = 0,
    penalty_shootout_total_shots = 0, current_penalty_round = 0
  where id = p_match returning * into m;
  return m;
end $$;

-- Revert also reinstates a cancelled match.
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
  elsif m.status = 'HALFTIME' then
    update public.matches set status='LIVE', period=1, clock_running=true, clock_started_at=now() where id=p_match returning * into m;
  elsif m.status = 'FULLTIME_REGULAR' then
    update public.matches set status='LIVE', period=2, clock_running=true, clock_started_at=now() where id=p_match returning * into m;
  elsif m.status = 'PENALTY_SHOOTOUT' then
    update public.matches set status='FULLTIME_REGULAR' where id=p_match returning * into m;
  elsif m.status = 'FINISHED' then
    update public.matches set status = case when penalty_shootout_total_shots > 0 then 'PENALTY_SHOOTOUT'::match_status else 'FULLTIME_REGULAR'::match_status end
      where id=p_match returning * into m;
  else
    raise exception 'Nothing to revert';
  end if;
  return m;
end $$;

grant execute on all functions in schema public to authenticated;
grant execute on function public.match_elapsed(public.matches) to anon;
