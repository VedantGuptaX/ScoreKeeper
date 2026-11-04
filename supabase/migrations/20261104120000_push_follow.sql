-- Push notifications: follow matches / teams, queue alerts (held back by the 30 s viewer delay),
-- and let the send-push Edge Function claim and deliver them through Firebase Cloud Messaging.
-- Viewers have no account, so everything is keyed by the phone's FCM token and goes through RPCs.
create extension if not exists pg_net with schema extensions;

create table if not exists public.devices (
  token      text primary key,
  created_at timestamptz not null default now(),
  last_seen  timestamptz not null default now()
);
create table if not exists public.follows (
  token  text not null references public.devices(token) on delete cascade,
  kind   text not null check (kind in ('match','team')),
  target text not null,                      -- match id, or lower-cased team name
  created_at timestamptz not null default now(),
  primary key (token, kind, target)
);
create table if not exists public.push_outbox (
  id         bigserial primary key,
  match_id   uuid references public.matches(id) on delete cascade,
  title      text not null,
  body       text not null,
  send_after timestamptz not null,
  claimed_at timestamptz,
  sent_at    timestamptz
);
create index if not exists push_outbox_due on public.push_outbox (send_after) where sent_at is null;

alter table public.devices     enable row level security;
alter table public.follows     enable row level security;
alter table public.push_outbox enable row level security;      -- no policies: only the functions below touch them

-- ---------- viewer RPCs (anonymous) ----------
create or replace function public.register_device(p_token text) returns void
language plpgsql security definer set search_path = public as $$
begin
  if p_token is null or length(p_token) < 20 then raise exception 'Bad token'; end if;
  insert into public.devices (token) values (p_token)
  on conflict (token) do update set last_seen = now();
end $$;

create or replace function public.follow(p_token text, p_kind text, p_target text) returns void
language plpgsql security definer set search_path = public as $$
begin
  perform public.register_device(p_token);
  insert into public.follows (token, kind, target) values (p_token, p_kind, lower(trim(p_target)))
  on conflict do nothing;
end $$;

create or replace function public.unfollow(p_token text, p_kind text, p_target text) returns void
language sql security definer set search_path = public as $$
  delete from public.follows where token = p_token and kind = p_kind and target = lower(trim(p_target));
$$;

create or replace function public.my_follows(p_token text) returns table(kind text, target text)
language sql security definer set search_path = public as $$
  select kind, target from public.follows where token = p_token;
$$;

grant execute on function public.register_device(text), public.follow(text,text,text),
  public.unfollow(text,text,text), public.my_follows(text) to anon, authenticated;

-- ---------- queue alerts when something happens ----------
create or replace function public.queue_match_alerts() returns trigger
language plpgsql security definer set search_path = public as $$
declare
  title text; body text; scorer text; at timestamptz := now() + make_interval(secs => public.viewer_delay_seconds());
  line text := new.team_a_name || ' ' || new.team_a_score || '–' || new.team_b_score || ' ' || new.team_b_name;
begin
  if new.team_a_score > old.team_a_score or new.team_b_score > old.team_b_score then
    select player_name into scorer from public.goal_events where match_id = new.id order by created_at desc limit 1;
    insert into public.push_outbox (match_id, title, body, send_after)
    values (new.id, '⚽ Goal!' || coalesce(' ' || scorer, ''), line, at);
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
      insert into public.push_outbox (match_id, title, body, send_after) values (new.id, title, body, at);
    end if;
  end if;
  return new;
end $$;
drop trigger if exists matches_alerts on public.matches;
create trigger matches_alerts after update on public.matches for each row execute function public.queue_match_alerts();

create or replace function public.queue_red_card_alert() returns trigger
language plpgsql security definer set search_path = public as $$
declare m public.matches;
begin
  if new.card_type = 'RED' then
    select * into m from public.matches where id = new.match_id;
    insert into public.push_outbox (match_id, title, body, send_after)
    values (new.match_id, '🟥 Red card' || coalesce(' ' || new.player_name, ''),
            m.team_a_name || ' vs ' || m.team_b_name, now() + make_interval(secs => public.viewer_delay_seconds()));
  end if;
  return new;
end $$;
drop trigger if exists cards_alerts on public.card_events;
create trigger cards_alerts after insert on public.card_events for each row execute function public.queue_red_card_alert();

-- ---------- used by the Edge Function (service role only) ----------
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
      where (f.kind = 'match' and f.target = mk.match_id::text)
         or (f.kind = 'team' and f.target in (lower(m.team_a_name), lower(m.team_b_name)))
    ), '{}')
  from marked mk;
end $$;

create or replace function public.finish_push(p_ids bigint[], p_dead_tokens text[] default '{}') returns void
language plpgsql security definer set search_path = public as $$
begin
  update public.push_outbox set sent_at = now() where id = any(p_ids);
  delete from public.devices where token = any(p_dead_tokens);      -- uninstalled apps
  delete from public.push_outbox where sent_at < now() - interval '1 day';
end $$;

revoke all on function public.claim_push(int), public.finish_push(bigint[], text[]) from public, anon, authenticated;
grant execute on function public.claim_push(int), public.finish_push(bigint[], text[]) to service_role;
