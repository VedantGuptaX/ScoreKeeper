-- Referee flow: rosters with photos, secure player join, assists, saves, reverts, clock control.

-- ---------- Players: photo + one jersey number per team ----------
alter table public.players
  add column if not exists photo_url text,
  add column if not exists joined_via text not null default 'referee';
create unique index if not exists players_unique_number
  on public.players (match_id, side, jersey_number) where jersey_number > 0;

-- ---------- Event columns ----------
alter table public.goal_events
  add column if not exists assist_player_id uuid references public.players(id) on delete set null,
  add column if not exists assist_name text;

create table if not exists public.save_events (
  id uuid primary key default gen_random_uuid(),
  match_id uuid not null references public.matches(id) on delete cascade,
  side team_side not null,
  player_id uuid references public.players(id) on delete set null,
  player_name text,
  match_time_seconds bigint not null default 0,
  created_at timestamptz not null default now()
);
create index if not exists save_events_match_idx on public.save_events(match_id);
alter table public.save_events enable row level security;
create policy "save_events public read" on public.save_events for select using (true);
create policy "save_events referee write" on public.save_events for all
  using (exists (select 1 from public.matches m where m.id = match_id and m.referee_id = auth.uid()))
  with check (exists (select 1 from public.matches m where m.id = match_id and m.referee_id = auth.uid()));

alter publication supabase_realtime add table public.players, public.save_events;

-- ---------- Secret join code (separate from the public SK- match ID) ----------
create table if not exists public.match_secrets (
  match_id uuid primary key references public.matches(id) on delete cascade,
  join_token text not null unique
);
alter table public.match_secrets enable row level security;
create policy "owner reads join token" on public.match_secrets for select
  using (exists (select 1 from public.matches m where m.id = match_id and m.referee_id = auth.uid()));

create or replace function public.gen_join_token() returns text
language plpgsql security definer set search_path = public as $$
declare chars text := 'ABCDEFGHJKMNPQRSTUVWXYZ23456789'; t text; i int;
begin
  loop
    t := '';
    for i in 1..6 loop t := t || substr(chars, 1 + floor(random() * length(chars))::int, 1); end loop;
    exit when not exists (select 1 from public.match_secrets where join_token = t);
  end loop;
  return t;
end $$;

create or replace function public.create_match_secret() returns trigger
language plpgsql security definer set search_path = public as $$
begin
  insert into public.match_secrets (match_id, join_token) values (new.id, public.gen_join_token());
  return new;
end $$;
drop trigger if exists matches_create_secret on public.matches;
create trigger matches_create_secret after insert on public.matches
  for each row execute function public.create_match_secret();

insert into public.match_secrets (match_id, join_token)
  select id, public.gen_join_token() from public.matches m
  where not exists (select 1 from public.match_secrets s where s.match_id = m.id);

-- ---------- Join (callable by anyone holding the code) ----------
create or replace function public.get_join_info(p_token text)
returns table (match_id uuid, match_name text, team_a text, team_b text, status match_status, a_count int, b_count int)
language sql security definer set search_path = public as $$
  select m.id, m.match_name, m.team_a_name, m.team_b_name, m.status,
    (select count(*)::int from public.players p where p.match_id = m.id and p.side = 'A'),
    (select count(*)::int from public.players p where p.match_id = m.id and p.side = 'B')
  from public.match_secrets s join public.matches m on m.id = s.match_id
  where s.join_token = upper(trim(p_token))
$$;

create or replace function public.join_match(
  p_token text, p_side team_side, p_name text, p_number int, p_position text, p_photo_url text default null
) returns text language plpgsql security definer set search_path = public as $$
declare m public.matches; starters int; total int; new_id uuid;
begin
  select ma.* into m from public.match_secrets s join public.matches ma on ma.id = s.match_id
    where s.join_token = upper(trim(p_token));
  if not found then raise exception 'Invalid join code'; end if;
  if m.status <> 'UPCOMING' then raise exception 'Joining is closed: the match has started'; end if;
  if coalesce(trim(p_name), '') = '' then raise exception 'Enter your name'; end if;
  if p_number is null or p_number < 1 or p_number > 99 then raise exception 'Jersey number must be 1-99'; end if;
  if p_position not in ('GK','CB','LB','RB','LWB','RWB','CDM','CM','CAM','LM','RM','LW','RW','CF','SS','ST') then
    raise exception 'Choose a position';
  end if;
  select count(*) into total from public.players where match_id = m.id and side = p_side;
  if total >= 23 then raise exception 'This team squad is full'; end if;
  select count(*) into starters from public.players where match_id = m.id and side = p_side and not is_substitute;
  begin
    insert into public.players (match_id, side, name, jersey_number, position, photo_url, is_substitute, joined_via)
    values (m.id, p_side, trim(p_name), p_number, p_position, p_photo_url, starters >= 11, 'link')
    returning id into new_id;
  exception when unique_violation then
    raise exception 'Jersey number % is already taken in this team', p_number;
  end;
  return new_id::text;
end $$;
grant execute on function public.get_join_info(text), public.join_match(text, team_side, text, int, text, text) to anon, authenticated;

-- ---------- Event functions with player references ----------
drop function if exists public.add_goal(uuid, team_side, text, boolean);
drop function if exists public.add_card(uuid, team_side, card_type, text);
drop function if exists public.add_substitution(uuid, team_side, text, text);

create or replace function public.add_goal(
  p_match uuid, p_side team_side, p_player_name text default null, p_own_goal boolean default false,
  p_player_id uuid default null, p_assist_id uuid default null, p_assist_name text default null
) returns public.goal_events language plpgsql as $$
declare m public.matches; ev public.goal_events;
begin
  m := public._owned_match(p_match);
  if m.status <> 'LIVE' then raise exception 'Goals can only be scored while the match is live'; end if;
  insert into public.goal_events (match_id, side, scorer_player_id, player_name, is_own_goal, assist_player_id, assist_name, match_time_seconds)
  values (p_match, p_side, p_player_id, p_player_name, p_own_goal, p_assist_id, p_assist_name, public.match_elapsed(m))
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
  if m.status not in ('LIVE','HALFTIME','FULLTIME_REGULAR') then raise exception 'Cards can only be shown during the match'; end if;
  insert into public.card_events (match_id, side, card_type, player_receiver_id, player_name, match_time_seconds)
  values (p_match, p_side, p_card, p_player_id, p_player_name, public.match_elapsed(m)) returning * into ev;
  if p_card = 'YELLOW' and (p_player_id is not null or p_player_name is not null) then
    select count(*) into prior from public.card_events
      where match_id = p_match and side = p_side and card_type = 'YELLOW' and not is_second_yellow
        and ((p_player_id is not null and player_receiver_id = p_player_id)
          or (p_player_id is null and player_name = p_player_name));
    if prior >= 2 then
      insert into public.card_events (match_id, side, card_type, player_receiver_id, player_name, match_time_seconds, is_second_yellow)
      values (p_match, p_side, 'RED', p_player_id, p_player_name, public.match_elapsed(m), true);
    end if;
  end if;
  return ev;
end $$;

create or replace function public.add_substitution(
  p_match uuid, p_side team_side, p_in text, p_out text, p_in_id uuid default null, p_out_id uuid default null
) returns public.substitution_events language plpgsql as $$
declare m public.matches; ev public.substitution_events; used int;
begin
  m := public._owned_match(p_match);
  if m.status not in ('LIVE','HALFTIME') then raise exception 'Substitutions only during play or at half time'; end if;
  select count(*) into used from public.substitution_events where match_id = p_match and side = p_side;
  if used >= m.max_substitutions then raise exception 'Substitution limit (%) reached for this team', m.max_substitutions; end if;
  insert into public.substitution_events (match_id, side, player_in_id, player_out_id, player_in_name, player_out_name, match_time_seconds)
  values (p_match, p_side, p_in_id, p_out_id, p_in, p_out, public.match_elapsed(m)) returning * into ev;
  return ev;
end $$;

create or replace function public.add_save(p_match uuid, p_side team_side, p_player_id uuid default null, p_player_name text default null)
returns public.save_events language plpgsql as $$
declare m public.matches; ev public.save_events;
begin
  m := public._owned_match(p_match);
  if m.status <> 'LIVE' then raise exception 'Saves can only be recorded while the match is live'; end if;
  insert into public.save_events (match_id, side, player_id, player_name, match_time_seconds)
  values (p_match, p_side, p_player_id, p_player_name, public.match_elapsed(m)) returning * into ev;
  return ev;
end $$;

-- ---------- Revert anything ----------
create or replace function public.delete_event(p_kind text, p_event uuid) returns void language plpgsql as $$
declare mid uuid; g public.goal_events;
begin
  if p_kind = 'goal' then
    select * into g from public.goal_events where id = p_event;
    if not found then raise exception 'Goal not found'; end if;
    perform public._owned_match(g.match_id);
    delete from public.goal_events where id = p_event;
    if g.side = 'A' then update public.matches set team_a_score = greatest(team_a_score - 1, 0) where id = g.match_id;
    else update public.matches set team_b_score = greatest(team_b_score - 1, 0) where id = g.match_id; end if;
  elsif p_kind = 'card' then
    select match_id into mid from public.card_events where id = p_event;
    if mid is null then raise exception 'Card not found'; end if;
    perform public._owned_match(mid);
    delete from public.card_events where id = p_event;
  elsif p_kind = 'sub' then
    select match_id into mid from public.substitution_events where id = p_event;
    if mid is null then raise exception 'Substitution not found'; end if;
    perform public._owned_match(mid);
    delete from public.substitution_events where id = p_event;
  elsif p_kind = 'save' then
    select match_id into mid from public.save_events where id = p_event;
    if mid is null then raise exception 'Save not found'; end if;
    perform public._owned_match(mid);
    delete from public.save_events where id = p_event;
  else
    raise exception 'Unknown event type';
  end if;
end $$;

-- Step the match back one phase (undo kick-off, half time, full time, finish...).
create or replace function public.revert_status(p_match uuid) returns public.matches language plpgsql as $$
declare m public.matches; elapsed bigint;
begin
  m := public._owned_match(p_match);
  elapsed := case when m.clock_running then extract(epoch from now() - m.clock_started_at)::bigint else 0 end;
  if m.status = 'LIVE' and m.period = 1 then
    update public.matches set status='UPCOMING', period=0, current_time_seconds=0, clock_running=false, clock_started_at=null
      where id=p_match returning * into m;
  elsif m.status = 'LIVE' and m.period = 2 then
    update public.matches set status='HALFTIME', current_time_seconds = m.current_time_seconds + elapsed, clock_running=false, clock_started_at=null
      where id=p_match returning * into m;
  elsif m.status = 'HALFTIME' then
    update public.matches set status='LIVE', period=1, clock_running=true, clock_started_at=now()
      where id=p_match returning * into m;
  elsif m.status = 'FULLTIME_REGULAR' then
    update public.matches set status='LIVE', period=2, clock_running=true, clock_started_at=now()
      where id=p_match returning * into m;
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

-- Fix the match clock (late kick-off, wrong start time...). Keeps running if it was running.
create or replace function public.set_clock(p_match uuid, p_seconds bigint) returns public.matches language plpgsql as $$
declare m public.matches;
begin
  m := public._owned_match(p_match);
  if p_seconds < 0 then raise exception 'Time cannot be negative'; end if;
  update public.matches set current_time_seconds = p_seconds,
    clock_started_at = case when clock_running then now() else null end
    where id = p_match returning * into m;
  return m;
end $$;

grant execute on all functions in schema public to authenticated;
grant execute on function public.match_elapsed(public.matches) to anon;

-- ---------- Player photos bucket (public read; small images only) ----------
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('player-photos', 'player-photos', true, 2097152, array['image/jpeg','image/png','image/webp'])
on conflict (id) do nothing;
drop policy if exists "player photos upload" on storage.objects;
create policy "player photos upload" on storage.objects for insert to anon, authenticated
  with check (bucket_id = 'player-photos');
