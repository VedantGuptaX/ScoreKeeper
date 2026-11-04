-- Offline queue support.
-- The app can store referee actions while there is no signal and send them later, in order.
--  * every action has a unique id, so a retry (e.g. the first response was lost) is applied at most once
--  * every action carries the moment it was tapped; the server replays it "as of" that moment, so a goal
--    tapped at 34:10 and synced 5 minutes later is still recorded at 34:10

-- ---------- "now" as of the replayed action ----------
create or replace function public.app_now() returns timestamptz language sql stable as $$
  select coalesce(nullif(current_setting('app.now_override', true), '')::timestamptz, clock_timestamp())
$$;

create or replace function public.server_time() returns timestamptz language sql stable as $$ select clock_timestamp() $$;
grant execute on function public.server_time() to anon, authenticated;

create or replace function public.match_elapsed(m public.matches) returns bigint
language sql stable as $$
  select m.current_time_seconds
       + case when m.clock_running then greatest(0, extract(epoch from public.app_now() - m.clock_started_at)::bigint) else 0 end
$$;

-- The clock-related functions now read public.app_now() instead of now().
create or replace function public.set_clock(p_match uuid, p_seconds bigint) returns public.matches language plpgsql as $$
declare m public.matches;
begin
  m := public._owned_match(p_match);
  if p_seconds < 0 then raise exception 'Time cannot be negative'; end if;
  update public.matches set current_time_seconds = p_seconds,
    clock_started_at = case when clock_running then public.app_now() else null end
    where id = p_match returning * into m;
  return m;
end $$;

create or replace function public.start_extra_time(p_match uuid, p_minutes int) returns public.matches
language plpgsql as $$
declare m public.matches;
begin
  m := public._owned_match(p_match);
  if m.status <> 'FULLTIME_REGULAR' then raise exception 'Extra time can only follow full time'; end if;
  if m.team_a_score <> m.team_b_score then raise exception 'Extra time is only played when the match is level'; end if;
  if p_minutes is null or p_minutes < 1 or p_minutes > 30 then raise exception 'Extra time must be 1 to 30 minutes per half'; end if;
  update public.matches set status = 'LIVE', period = 3, extra_time_minutes = p_minutes,
    current_time_seconds = total_duration_minutes * 60, clock_running = true, clock_started_at = public.app_now()
  where id = p_match returning * into m;
  return m;
end $$;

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

  elapsed := case when m.clock_running then greatest(0, extract(epoch from public.app_now() - m.clock_started_at)::bigint) else 0 end;

  if p_status = 'LIVE' then
    update public.matches set
      status = 'LIVE',
      period = case when m.status = 'UPCOMING' then 1 when m.period = 3 then 4 else 2 end,
      current_time_seconds = case
        when m.status = 'UPCOMING' then 0
        when m.period = 3 then greatest(m.current_time_seconds, m.total_duration_minutes * 60 + m.extra_time_minutes * 60)
        else greatest(m.current_time_seconds, m.total_duration_minutes * 30) end,
      clock_running = true, clock_started_at = public.app_now()
    where id = p_match returning * into m;
  else
    update public.matches set status = p_status, current_time_seconds = m.current_time_seconds + elapsed,
      clock_running = false, clock_started_at = null
    where id = p_match returning * into m;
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
  elapsed := case when m.clock_running then greatest(0, extract(epoch from public.app_now() - m.clock_started_at)::bigint) else 0 end;
  if m.status = 'CANCELLED' then
    update public.matches set status='UPCOMING' where id=p_match returning * into m;
  elsif m.status = 'LIVE' and m.period = 1 then
    update public.matches set status='UPCOMING', period=0, current_time_seconds=0, clock_running=false, clock_started_at=null
      where id=p_match returning * into m;
  elsif m.status = 'LIVE' and m.period = 2 then
    update public.matches set status='HALFTIME', current_time_seconds = m.current_time_seconds + elapsed, clock_running=false, clock_started_at=null
      where id=p_match returning * into m;
  elsif m.status = 'LIVE' and m.period = 3 then
    update public.matches set status='FULLTIME_REGULAR', period=2, extra_time_minutes=0, current_time_seconds = total_duration_minutes * 60,
      clock_running=false, clock_started_at=null where id=p_match returning * into m;
  elsif m.status = 'LIVE' and m.period = 4 then
    update public.matches set status='HALFTIME', period=3, current_time_seconds = m.current_time_seconds + elapsed, clock_running=false, clock_started_at=null
      where id=p_match returning * into m;
  elsif m.status = 'HALFTIME' then
    update public.matches set status='LIVE', clock_running=true, clock_started_at=public.app_now() where id=p_match returning * into m;
  elsif m.status = 'FULLTIME_REGULAR' then
    update public.matches set status='LIVE', period=2, clock_running=true, clock_started_at=public.app_now() where id=p_match returning * into m;
  elsif m.status = 'FULLTIME_EXTRA' then
    update public.matches set status='LIVE', period=4, clock_running=true, clock_started_at=public.app_now() where id=p_match returning * into m;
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

-- ---------- idempotent operation log ----------
create table if not exists public.referee_ops (
  op_id      uuid primary key,
  user_id    uuid not null default auth.uid(),
  match_id   uuid,
  applied_at timestamptz not null default now()
);
alter table public.referee_ops enable row level security;
drop policy if exists "own ops" on public.referee_ops;
create policy "own ops" on public.referee_ops for all using (user_id = auth.uid()) with check (user_id = auth.uid());

-- ---------- the single entry point for queued actions ----------
create or replace function public.referee_op(
  p_op uuid, p_match uuid, p_kind text, p_args jsonb default '{}'::jsonb, p_at timestamptz default null
) returns text language plpgsql as $$
declare a jsonb := coalesce(p_args, '{}'::jsonb); at_ts timestamptz;
begin
  if auth.uid() is null then raise exception 'Login required'; end if;
  insert into public.referee_ops (op_id, match_id) values (p_op, p_match) on conflict (op_id) do nothing;
  if not found then return 'duplicate'; end if;          -- already applied: do nothing (safe retry)

  if p_at is not null then                                -- replay "as of" the moment of the tap (never in the future)
    at_ts := least(greatest(p_at, clock_timestamp() - interval '12 hours'), clock_timestamp());
    perform set_config('app.now_override', at_ts::text, true);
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
grant execute on function public.referee_op(uuid, uuid, text, jsonb, timestamptz) to authenticated;

-- housekeeping: forget old operation ids (a retry never arrives after a week)
create or replace function public.purge_expired_matches() returns int
language plpgsql security definer set search_path = public as $$
declare n int;
begin
  delete from public.matches where expires_at <= now();
  get diagnostics n = row_count;
  delete from public.referee_ops where applied_at < now() - interval '7 days';
  return n;
end $$;
revoke all on function public.purge_expired_matches() from public, anon, authenticated;

grant execute on all functions in schema public to authenticated;
grant execute on function public.match_elapsed(public.matches) to anon;
