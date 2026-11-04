-- 1) Players can withdraw themselves (before kick-off) using a private code returned only to them.
create table if not exists public.player_secrets (
  player_id uuid primary key references public.players(id) on delete cascade,
  withdraw_token text not null unique
);
alter table public.player_secrets enable row level security;   -- no policies: only SECURITY DEFINER functions can touch it

drop function if exists public.join_match(text, team_side, text, int, text, text);
create or replace function public.join_match(
  p_token text, p_side team_side, p_name text, p_number int, p_position text, p_photo_url text default null
) returns text language plpgsql security definer set search_path = public as $$
declare m public.matches; starters int; total int; new_id uuid; need int; wt text;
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
  wt := replace(gen_random_uuid()::text, '-', '');
  insert into public.player_secrets (player_id, withdraw_token) values (new_id, wt);
  return wt;                       -- the player keeps this to withdraw; never readable by anyone else
end $$;
grant execute on function public.join_match(text, team_side, text, int, text, text) to anon, authenticated;

create or replace function public.withdraw_player(p_withdraw_token text) returns boolean
language plpgsql security definer set search_path = public as $$
declare pid uuid; st match_status;
begin
  select s.player_id, m.status into pid, st
    from public.player_secrets s join public.players p on p.id = s.player_id join public.matches m on m.id = p.match_id
    where s.withdraw_token = p_withdraw_token;
  if pid is null then raise exception 'Nothing to withdraw (already removed?)'; end if;
  if st <> 'UPCOMING' then raise exception 'The match has started. Ask the referee to remove you.'; end if;
  delete from public.players where id = pid;
  return true;
end $$;
grant execute on function public.withdraw_player(text) to anon, authenticated;

-- 2) Moving a player to the other team is only possible before the match starts.
create or replace function public.players_lock_side() returns trigger language plpgsql as $$
declare st match_status;
begin
  if new.side is distinct from old.side then
    select status into st from public.matches where id = new.match_id;
    if st <> 'UPCOMING' then raise exception 'A player can only change team before the match starts'; end if;
  end if;
  return new;
end $$;
drop trigger if exists players_lock_side_trg on public.players;
create trigger players_lock_side_trg before update on public.players
  for each row execute function public.players_lock_side();

-- 3) Substitutions: no limit.
create or replace function public.add_substitution(
  p_match uuid, p_side team_side, p_in text, p_out text, p_in_id uuid default null, p_out_id uuid default null
) returns public.substitution_events language plpgsql as $$
declare m public.matches; ev public.substitution_events;
begin
  m := public._owned_match(p_match);
  if m.status not in ('LIVE','HALFTIME') then raise exception 'Substitutions only during play or at half time'; end if;
  insert into public.substitution_events (match_id, side, player_in_id, player_out_id, player_in_name, player_out_name, match_time_seconds)
  values (p_match, p_side, p_in_id, p_out_id, p_in, p_out, public.match_elapsed(m)) returning * into ev;
  return ev;
end $$;
grant execute on function public.add_substitution(uuid, team_side, text, text, uuid, uuid) to authenticated;
alter table public.matches alter column max_substitutions set default 99;
