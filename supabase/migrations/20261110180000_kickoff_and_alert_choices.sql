-- Three things for followers:
--   1. a kick-off time on matches (the referee can set it), with a reminder alert 15 minutes before
--   2. every alert has a kind: goal, card, status (kick-off / half time / full time ...) or match (new match, reminder, player in a match)
--   3. each phone chooses which kinds it wants; the choice is applied on the server, so unwanted alerts are never sent

-- ===== 1. kick-off time =====
alter table public.matches add column if not exists kickoff_at timestamptz;

-- host_match gets an optional kick-off time. Old callers that leave it out keep working.
drop function if exists public.host_match(text, text, int, text, text, int, text, text);
create or replace function public.host_match(
  p_name text, p_location text, p_duration integer, p_team_a text, p_team_b text,
  p_max_subs integer default 5, p_formation_a text default '4-4-2', p_formation_b text default '4-4-2',
  p_kickoff timestamptz default null
) returns uuid
language plpgsql as $$
declare new_id uuid;
begin
  if auth.uid() is null then raise exception 'Login required'; end if;
  if p_formation_a !~ '^[1-9](-[1-9]){1,4}$' or p_formation_b !~ '^[1-9](-[1-9]){1,4}$' then
    raise exception 'Invalid formation';
  end if;
  if public.formation_players(p_formation_a) not between 5 and 11 or public.formation_players(p_formation_b) not between 5 and 11 then
    raise exception 'A formation must have between 5 and 11 players including the goalkeeper';
  end if;
  insert into public.matches (match_name, location, total_duration_minutes, team_a_name, team_b_name, max_substitutions, team_a_formation, team_b_formation, kickoff_at)
  values (p_name, coalesce(p_location, ''), p_duration, p_team_a, p_team_b, p_max_subs, p_formation_a, p_formation_b, p_kickoff)
  returning id into new_id;
  return new_id;
end $$;
grant execute on function public.host_match(text, text, int, text, text, int, text, text, timestamptz) to authenticated;

-- ===== 2. kick-off reminder (cron, every minute) =====
create table if not exists public.kickoff_reminders (
  match_id  uuid primary key references public.matches(id) on delete cascade,
  queued_at timestamptz not null default now()
);
alter table public.kickoff_reminders enable row level security;   -- no policies: only the function below touches it

create or replace function public.queue_kickoff_reminders() returns int
language plpgsql security definer set search_path = public as $$
declare r record; n int := 0;
begin
  for r in
    select m.* from public.matches m
    where m.status = 'UPCOMING' and m.kickoff_at is not null
      and m.kickoff_at > now() and m.kickoff_at <= now() + interval '15 minutes'
      and not exists (select 1 from public.kickoff_reminders k where k.match_id = m.id)
  loop
    insert into public.kickoff_reminders (match_id) values (r.id);
    insert into public.push_outbox (match_id, title, body, send_after, kind)
    values (
      r.id,
      '⏰ Kick-off in ' || greatest(round(extract(epoch from (r.kickoff_at - now())) / 60)::int, 1) || ' min',
      r.team_a_name || ' vs ' || r.team_b_name || coalesce(' · ' || nullif(r.match_name, ''), ''),
      now(), 'match'
    );
    n := n + 1;
  end loop;
  return n;
end $$;
revoke all on function public.queue_kickoff_reminders() from public, anon, authenticated;

select cron.unschedule(jobid) from cron.job where jobname = 'kickoff-reminders';
select cron.schedule('kickoff-reminders', '* * * * *', $cron$ select public.queue_kickoff_reminders() $cron$);

-- ===== 3. alert kinds and per-phone choices =====
alter table public.push_outbox add column if not exists kind text;                    -- goal | card | status | match
alter table public.devices add column if not exists alert_prefs jsonb not null default '{}'::jsonb;   -- {"goal": false, ...}; a missing key means on

create or replace function public.set_alert_prefs(p_token text, p_prefs jsonb) returns void
language plpgsql security definer set search_path = public as $$
begin
  perform public.register_device(p_token);
  update public.devices set alert_prefs = coalesce((
    select jsonb_object_agg(e.key, e.value) from jsonb_each(coalesce(p_prefs, '{}'::jsonb)) e
    where e.key in ('goal', 'card', 'status', 'match') and jsonb_typeof(e.value) = 'boolean'
  ), '{}'::jsonb) where token = p_token;
end $$;
grant execute on function public.set_alert_prefs(text, jsonb) to anon, authenticated;

-- claim_push now skips phones that switched this kind of alert off.
create or replace function public.claim_push(p_limit int default 20)
returns table(id bigint, match_id uuid, title text, body text, tokens text[])
language plpgsql security definer set search_path = public as $$
begin
  return query
  with due as (
    select o.id from public.push_outbox o
    where o.sent_at is null and o.send_after <= now()
      and (o.claimed_at is null or o.claimed_at < now() - interval '2 minutes')
    order by o.id limit p_limit for update skip locked
  ), marked as (
    update public.push_outbox o set claimed_at = now() from due where o.id = due.id returning o.*
  )
  select mk.id, mk.match_id, mk.title, mk.body,
    coalesce((
      select array_agg(distinct f.token) from public.follows f
      join public.devices dv on dv.token = f.token
      left join public.matches m on m.id = mk.match_id
      where case
        when mk.only_player is not null then f.kind = 'player' and f.target = mk.only_player
        else (f.kind = 'match' and f.target = mk.match_id::text)
          or (f.kind = 'team' and f.target in (lower(m.team_a_name), lower(m.team_b_name)))
          or (f.kind = 'player' and f.target in (select lower(trim(p.name)) from public.players p where p.match_id = mk.match_id))
      end
      and coalesce((dv.alert_prefs ->> mk.kind)::boolean, true)
    ), '{}')
  from marked mk;
end $$;
revoke all on function public.claim_push(int) from public, anon, authenticated;
grant execute on function public.claim_push(int) to service_role;

-- The alert triggers, now saying what kind of alert each one is.
CREATE OR REPLACE FUNCTION public.queue_match_alerts()
 RETURNS trigger
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'public'
AS $function$
declare
  title text; body text; scorer text; at timestamptz := now() + make_interval(secs => public.viewer_delay_seconds());
  line text := new.team_a_name || ' ' || new.team_a_score || '–' || new.team_b_score || ' ' || new.team_b_name;
begin
  if new.team_a_score > old.team_a_score or new.team_b_score > old.team_b_score then
    select player_name into scorer from public.goal_events where match_id = new.id order by created_at desc limit 1;
    insert into public.push_outbox (match_id, title, body, send_after, kind)
    values (new.id, '⚽ Goal!' || coalesce(' ' || scorer, ''), line, at, 'goal');
  end if;

  if new.status is distinct from old.status then
    title := case
      when old.status = 'UPCOMING' and new.status = 'LIVE' then 'Kick-off'
      when new.status = 'HALFTIME' then 'Half time'
      when old.status = 'HALFTIME' and new.status = 'LIVE' then case when new.period >= 3 then 'Extra time resumes' else 'Second half under way' end
      when new.status = 'FULLTIME_REGULAR' then 'Full time'
      when new.status = 'FULLTIME_EXTRA' then 'Full time after extra time'
      when new.status = 'PENALTY_SHOOTOUT' then 'Penalty shoot-out'
      when new.status = 'FINISHED' and old.status not in ('FULLTIME_REGULAR','FULLTIME_EXTRA') then 'Full time'
      when new.status = 'FINISHED' and new.team_a_penalty_score + new.team_b_penalty_score > 0 then 'Full time (pens)'
      when new.status = 'CANCELLED' then 'Match cancelled'
    end;
    if title is not null then
      body := line || case when new.team_a_penalty_score + new.team_b_penalty_score > 0
                           then ' (pens ' || new.team_a_penalty_score || '–' || new.team_b_penalty_score || ')' else '' end;
      insert into public.push_outbox (match_id, title, body, send_after, kind) values (new.id, title, body, at, 'status');
    end if;
  end if;
  return new;
end $function$
;

CREATE OR REPLACE FUNCTION public.queue_red_card_alert()
 RETURNS trigger
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'public'
AS $function$
declare m public.matches;
begin
  if new.card_type = 'RED' then
    select * into m from public.matches where id = new.match_id;
    insert into public.push_outbox (match_id, title, body, send_after, kind)
    values (new.match_id, '🟥 Red card' || coalesce(' ' || new.player_name, ''),
            m.team_a_name || ' vs ' || m.team_b_name, now() + make_interval(secs => public.viewer_delay_seconds()), 'card');
  end if;
  return new;
end $function$
;

create or replace function public.queue_new_match_alert() returns trigger
language plpgsql security definer set search_path = public as $$
begin
  if exists (
    select 1 from public.follows
    where kind = 'team' and target in (lower(trim(new.team_a_name)), lower(trim(new.team_b_name)))
  ) then
    insert into public.push_outbox (match_id, title, body, send_after, kind)
    values (
      new.id, '📅 New match',
      new.team_a_name || ' vs ' || new.team_b_name || coalesce(' · ' || nullif(new.match_name, ''), ''),
      now() + make_interval(secs => public.viewer_delay_seconds()), 'match'
    );
  end if;
  return new;
end $$;

create or replace function public.queue_player_match_alert() returns trigger
language plpgsql security definer set search_path = public as $$
declare m public.matches; who text := lower(trim(new.name));
begin
  if exists (select 1 from public.follows where kind = 'player' and target = who)
     and not exists (select 1 from public.push_outbox where match_id = new.match_id and only_player = who) then
    select * into m from public.matches where id = new.match_id;
    insert into public.push_outbox (match_id, title, body, send_after, only_player, kind)
    values (
      new.match_id, '👤 ' || trim(new.name) || ' is playing',
      m.team_a_name || ' vs ' || m.team_b_name || coalesce(' · ' || nullif(m.match_name, ''), ''),
      now() + make_interval(secs => public.viewer_delay_seconds()), who, 'match'
    );
  end if;
  return new;
end $$;
