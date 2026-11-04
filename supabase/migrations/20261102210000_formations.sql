-- Team formations, chosen by the referee when hosting (before the start).
-- Format "d-m-f" with 2-5 lines, e.g. 4-4-2, 4-2-3-1, 3-5-2. The goalkeeper is implicit (+1).

alter table public.matches
  add column if not exists team_a_formation text not null default '4-4-2',
  add column if not exists team_b_formation text not null default '4-4-2';

alter table public.matches drop constraint if exists matches_formation_format;
alter table public.matches add constraint matches_formation_format check (
  team_a_formation ~ '^[1-9](-[1-9]){1,4}$' and team_b_formation ~ '^[1-9](-[1-9]){1,4}$');

-- Players on the pitch for a formation (outfield + goalkeeper).
create or replace function public.formation_players(f text) returns int language sql immutable as $$
  select 1 + coalesce(sum(x::int), 0)::int from unnest(string_to_array(f, '-')) as x
$$;

-- host_match now takes both formations.
drop function if exists public.host_match(text, text, int, text, text, int);
create or replace function public.host_match(
  p_name text, p_location text, p_duration int, p_team_a text, p_team_b text, p_max_subs int default 5,
  p_formation_a text default '4-4-2', p_formation_b text default '4-4-2'
) returns uuid language plpgsql as $$
declare new_id uuid;
begin
  if auth.uid() is null then raise exception 'Login required'; end if;
  if p_formation_a !~ '^[1-9](-[1-9]){1,4}$' or p_formation_b !~ '^[1-9](-[1-9]){1,4}$' then
    raise exception 'Invalid formation';
  end if;
  if public.formation_players(p_formation_a) not between 5 and 11 or public.formation_players(p_formation_b) not between 5 and 11 then
    raise exception 'A formation must have between 5 and 11 players including the goalkeeper';
  end if;
  insert into public.matches (match_name, location, total_duration_minutes, team_a_name, team_b_name, max_substitutions, team_a_formation, team_b_formation)
  values (p_name, coalesce(p_location, ''), p_duration, p_team_a, p_team_b, p_max_subs, p_formation_a, p_formation_b)
  returning id into new_id;
  return new_id;
end $$;
grant execute on function public.host_match(text, text, int, text, text, int, text, text) to authenticated;

-- Joining players become starters until the team's formation is full, then substitutes.
create or replace function public.join_match(
  p_token text, p_side team_side, p_name text, p_number int, p_position text, p_photo_url text default null
) returns text language plpgsql security definer set search_path = public as $$
declare m public.matches; starters int; total int; new_id uuid; need int;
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
  need := public.formation_players(case when p_side = 'A' then m.team_a_formation else m.team_b_formation end);
  select count(*) into total from public.players where match_id = m.id and side = p_side;
  if total >= need + 12 then raise exception 'This team squad is full'; end if;
  select count(*) into starters from public.players where match_id = m.id and side = p_side and not is_substitute;
  begin
    insert into public.players (match_id, side, name, jersey_number, position, photo_url, is_substitute, joined_via)
    values (m.id, p_side, trim(p_name), p_number, p_position, p_photo_url, starters >= need, 'link')
    returning id into new_id;
  exception when unique_violation then
    raise exception 'Jersey number % is already taken in this team', p_number;
  end;
  return new_id::text;
end $$;
grant execute on function public.join_match(text, team_side, text, int, text, text) to anon, authenticated;

-- get_join_info also reports formations so the join form can show them.
drop function if exists public.get_join_info(text);
create or replace function public.get_join_info(p_token text)
returns table (match_id uuid, match_name text, team_a text, team_b text, status match_status, a_count int, b_count int)
language sql security definer set search_path = public as $$
  select m.id, m.match_name, m.team_a_name, m.team_b_name, m.status,
    (select count(*)::int from public.players p where p.match_id = m.id and p.side = 'A'),
    (select count(*)::int from public.players p where p.match_id = m.id and p.side = 'B')
  from public.match_secrets s join public.matches m on m.id = s.match_id
  where s.join_token = upper(trim(p_token))
$$;
grant execute on function public.get_join_info(text) to anon, authenticated;

update public.matches set team_a_formation = '4-4-2', team_b_formation = '4-4-2' where team_a_formation is null;
