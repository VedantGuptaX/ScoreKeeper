-- ScoreKeeper schema for Supabase (Postgres). Run in Dashboard -> SQL Editor.
-- Mirrors the Kotlin models in app/src/main/java/com/dev/scorekeeper/data/model.
-- Auth: Supabase Auth (email + password, email confirmation) replaces Firebase Auth.
-- Access: anyone (anon) can read matches/events; only the referee who owns a match can write.

-- ---------- Enums ----------
create type match_status as enum
  ('UPCOMING','LIVE','HALFTIME','FULLTIME_REGULAR','PENALTY_SHOOTOUT','FINISHED');
create type team_side as enum ('A','B');
create type card_type as enum ('YELLOW','RED');

-- ---------- Referee profile (User.kt) ----------
create table public.profiles (
  id        uuid primary key references auth.users(id) on delete cascade,
  email     text,
  username  text,
  created_at timestamptz not null default now()
);

-- Auto-create a profile on signup
create function public.handle_new_user() returns trigger
language plpgsql security definer set search_path = public as $$
begin
  insert into public.profiles (id, email) values (new.id, new.email);
  return new;
end $$;
create trigger on_auth_user_created
  after insert on auth.users
  for each row execute function public.handle_new_user();

-- ---------- Matches (Match.kt + TeamStatus inlined) ----------
create table public.matches (
  id            uuid primary key default gen_random_uuid(),
  referee_id    uuid not null default auth.uid() references public.profiles(id) on delete cascade,
  match_name    text not null,
  location      text not null default '',
  total_duration_minutes int not null default 90 check (total_duration_minutes > 0),
  current_time_seconds   bigint not null default 0,
  status        match_status not null default 'UPCOMING',
  team_a_name   text not null,
  team_a_logo_url text not null default '',
  team_a_score  int not null default 0,
  team_a_penalty_score int not null default 0,
  team_b_name   text not null,
  team_b_logo_url text not null default '',
  team_b_score  int not null default 0,
  team_b_penalty_score int not null default 0,
  halftime_extra_time_seconds bigint not null default 0,
  fulltime_extra_time_seconds bigint not null default 0,
  penalty_shootout_total_shots int not null default 0,
  current_penalty_round int not null default 0,
  last_update_time timestamptz not null default now(),   -- replaces @ServerTimestamp
  created_at    timestamptz not null default now()
);
create index matches_status_idx on public.matches(status);
create index matches_referee_idx on public.matches(referee_id);

create function public.touch_last_update() returns trigger
language plpgsql as $$
begin new.last_update_time = now(); return new; end $$;
create trigger matches_touch before update on public.matches
  for each row execute function public.touch_last_update();

-- ---------- Players (Player.kt); team = side within a match ----------
create table public.players (
  id        uuid primary key default gen_random_uuid(),
  match_id  uuid not null references public.matches(id) on delete cascade,
  side      team_side not null,
  name      text not null,
  jersey_number int not null default 0,
  position  text not null default '',
  is_captain boolean not null default false,
  is_substitute boolean not null default false,
  is_active_on_field boolean not null default false,
  goals_scored int not null default 0,
  yellow_cards int not null default 0,
  red_cards    int not null default 0
);
create index players_match_idx on public.players(match_id);

-- ---------- Events ----------
create table public.goal_events (
  id        uuid primary key default gen_random_uuid(),
  match_id  uuid not null references public.matches(id) on delete cascade,
  side      team_side not null,
  scorer_player_id uuid references public.players(id) on delete set null,
  match_time_seconds bigint not null default 0,
  created_at timestamptz not null default now()
);
create table public.card_events (
  id        uuid primary key default gen_random_uuid(),
  match_id  uuid not null references public.matches(id) on delete cascade,
  side      team_side not null,
  player_receiver_id uuid references public.players(id) on delete set null,
  card_type card_type not null default 'YELLOW',
  match_time_seconds bigint not null default 0,
  created_at timestamptz not null default now()
);
create table public.substitution_events (
  id        uuid primary key default gen_random_uuid(),
  match_id  uuid not null references public.matches(id) on delete cascade,
  side      team_side not null,
  player_in_id  uuid references public.players(id) on delete set null,
  player_out_id uuid references public.players(id) on delete set null,/
  match_time_seconds bigint not null default 0,
  created_at timestamptz not null default now()
);
create table public.penalty_events (
  id        uuid primary key default gen_random_uuid(),
  match_id  uuid not null references public.matches(id) on delete cascade,
  side      team_side not null,
  player_kicker_id uuid references public.players(id) on delete set null,
  is_goal   boolean not null default false,
  penalty_shot_number int not null default 0,
  created_at timestamptz not null default now()
);
create index goal_events_match_idx on public.goal_events(match_id);
create index card_events_match_idx on public.card_events(match_id);
create index sub_events_match_idx  on public.substitution_events(match_id);
create index pen_events_match_idx  on public.penalty_events(match_id);

-- ---------- Row Level Security ----------
alter table public.profiles            enable row level security;
alter table public.matches             enable row level security;
alter table public.players             enable row level security;
alter table public.goal_events         enable row level security;
alter table public.card_events         enable row level security;
alter table public.substitution_events enable row level security;
alter table public.penalty_events      enable row level security;

create policy "own profile read"   on public.profiles for select using (id = auth.uid());
create policy "own profile update" on public.profiles for update using (id = auth.uid());

create policy "matches public read" on public.matches for select using (true);
create policy "matches referee insert" on public.matches for insert
  with check (referee_id = auth.uid());
create policy "matches referee update" on public.matches for update
  using (referee_id = auth.uid());
create policy "matches referee delete" on public.matches for delete
  using (referee_id = auth.uid());

-- Child tables: public read, write only if you own the parent match
do $$
declare t text;
begin
  foreach t in array array['players','goal_events','card_events','substitution_events','penalty_events']
  loop
    execute format('create policy "%1$s public read" on public.%1$s for select using (true)', t);
    execute format($p$create policy "%1$s referee write" on public.%1$s for all
      using (exists (select 1 from public.matches m where m.id = match_id and m.referee_id = auth.uid()))
      with check (exists (select 1 from public.matches m where m.id = match_id and m.referee_id = auth.uid()))$p$, t);
  end loop;c
end $$;

-- ---------- Realtime (viewers get live score updates) ----------
alter publication supabase_realtime add table
  public.matches, public.goal_events, public.card_events,
  public.substitution_events, public.penalty_events;
