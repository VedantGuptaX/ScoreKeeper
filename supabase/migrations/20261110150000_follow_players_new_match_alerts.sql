-- Follow players, and tell followers when there is a match for them:
--   * a team is followed  -> alert when a new match is set up for that team
--   * a player is followed -> alert when that player is added to a match, then the usual kick-off / goal /
--     card / full-time alerts of that match (like following the match itself)
-- Player follows are keyed by the lower-cased player name, the same way team follows use the team name.

alter table public.follows drop constraint if exists follows_kind_check;
alter table public.follows add constraint follows_kind_check check (kind in ('match', 'team', 'player'));

-- When set, only followers of this player (lower-cased name) get the alert.
alter table public.push_outbox add column if not exists only_player text;

-- Same as before, plus: followers of a player in the match get the match's alerts, and player-only alerts
-- go to that player's followers alone.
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
      left join public.matches m on m.id = mk.match_id
      where case
        when mk.only_player is not null then f.kind = 'player' and f.target = mk.only_player
        else (f.kind = 'match' and f.target = mk.match_id::text)
          or (f.kind = 'team' and f.target in (lower(m.team_a_name), lower(m.team_b_name)))
          or (f.kind = 'player' and f.target in (select lower(trim(p.name)) from public.players p where p.match_id = mk.match_id))
      end
    ), '{}')
  from marked mk;
end $$;

revoke all on function public.claim_push(int) from public, anon, authenticated;
grant execute on function public.claim_push(int) to service_role;

-- A new match for a followed team.
create or replace function public.queue_new_match_alert() returns trigger
language plpgsql security definer set search_path = public as $$
begin
  if exists (
    select 1 from public.follows
    where kind = 'team' and target in (lower(trim(new.team_a_name)), lower(trim(new.team_b_name)))
  ) then
    insert into public.push_outbox (match_id, title, body, send_after)
    values (
      new.id, '📅 New match',
      new.team_a_name || ' vs ' || new.team_b_name || coalesce(' · ' || nullif(new.match_name, ''), ''),
      now() + make_interval(secs => public.viewer_delay_seconds())
    );
  end if;
  return new;
end $$;
drop trigger if exists matches_new_alert on public.matches;
create trigger matches_new_alert after insert on public.matches for each row execute function public.queue_new_match_alert();

-- A followed player is added to a match (once per match).
create or replace function public.queue_player_match_alert() returns trigger
language plpgsql security definer set search_path = public as $$
declare m public.matches; who text := lower(trim(new.name));
begin
  if exists (select 1 from public.follows where kind = 'player' and target = who)
     and not exists (select 1 from public.push_outbox where match_id = new.match_id and only_player = who) then
    select * into m from public.matches where id = new.match_id;
    insert into public.push_outbox (match_id, title, body, send_after, only_player)
    values (
      new.match_id, '👤 ' || trim(new.name) || ' is playing',
      m.team_a_name || ' vs ' || m.team_b_name || coalesce(' · ' || nullif(m.match_name, ''), ''),
      now() + make_interval(secs => public.viewer_delay_seconds()), who
    );
  end if;
  return new;
end $$;
drop trigger if exists players_follow_alert on public.players;
create trigger players_follow_alert after insert on public.players for each row execute function public.queue_player_match_alert();
