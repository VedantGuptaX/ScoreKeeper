-- Requests for invite-only (experimental) features, and how an admin answers them.
--
-- A signed-in user asks through request_access(); the row can then only be changed by someone with direct database
-- access (the Supabase dashboard Table Editor, the SQL editor, the service role). Changing a request's status is
-- the whole approval workflow: a trigger grants or takes back the feature on the user's account, in app metadata
-- (auth.users.raw_app_meta_data -> 'experimental_features'), which users cannot edit themselves.
-- Statuses: pending (waiting) -> approved | denied; approved -> revoked (take it back later).

create table if not exists public.access_requests (
  id          uuid primary key default gen_random_uuid(),
  user_id     uuid not null references auth.users(id) on delete cascade,
  email       text not null,
  feature     text not null check (feature in ('demo_mode')),
  reason      text not null check (length(trim(reason)) between 3 and 100),
  description text not null check (length(trim(description)) between 10 and 1000),
  status      text not null default 'pending' check (status in ('pending', 'approved', 'denied', 'revoked')),
  admin_note  text,                         -- shown to the user when you decline, or add a comment on approval
  created_at  timestamptz not null default now(),
  decided_at  timestamptz
);
-- one open request per person and feature
create unique index if not exists access_requests_one_pending on public.access_requests (user_id, feature) where status = 'pending';
create index if not exists access_requests_status on public.access_requests (status, created_at desc);

alter table public.access_requests enable row level security;
drop policy if exists "own access requests read" on public.access_requests;
create policy "own access requests read" on public.access_requests for select using (user_id = auth.uid());
-- nobody changes this table through the app's API: asking goes through request_access(), answering needs database access
revoke all on public.access_requests from anon, authenticated;
grant select on public.access_requests to authenticated;

create or replace function public.request_access(p_feature text, p_reason text, p_description text) returns void
language plpgsql security definer set search_path = public as $$
declare uid uuid := auth.uid(); mail text; granted jsonb;
begin
  if uid is null then raise exception 'Sign in to request access.'; end if;
  if p_feature is null or p_feature not in ('demo_mode') then raise exception 'Unknown feature.'; end if;
  if length(trim(coalesce(p_reason, ''))) not between 3 and 100 then raise exception 'Give a short reason (3 to 100 characters).'; end if;
  if length(trim(coalesce(p_description, ''))) not between 10 and 1000 then raise exception 'Describe why you want access (10 to 1000 characters).'; end if;

  select email, raw_app_meta_data -> 'experimental_features' into mail, granted from auth.users where id = uid;
  if granted is not null and jsonb_typeof(granted) = 'array' and granted ? p_feature then raise exception 'You already have access.'; end if;
  if (select count(*) from public.access_requests where user_id = uid and created_at > now() - interval '1 day') >= 3 then
    raise exception 'Too many requests today. Please try again tomorrow.';
  end if;

  insert into public.access_requests (user_id, email, feature, reason, description)
  values (uid, coalesce(mail, ''), p_feature, trim(p_reason), trim(p_description));
exception when unique_violation then
  raise exception 'You already have a request waiting for review.';
end $$;
revoke all on function public.request_access(text, text, text) from public, anon;
grant execute on function public.request_access(text, text, text) to authenticated;

-- Grants or takes back the feature when an admin changes a request's status.
create or replace function public.apply_access_decision() returns trigger
language plpgsql security definer set search_path = public as $$
begin
  if new.status is distinct from old.status then
    new.decided_at := now();
    if new.status = 'approved' then
      update auth.users u set raw_app_meta_data = coalesce(u.raw_app_meta_data, '{}'::jsonb) || jsonb_build_object('experimental_features',
        (select coalesce(jsonb_agg(distinct f), '[]'::jsonb) from (
           select jsonb_array_elements_text(case when jsonb_typeof(u.raw_app_meta_data -> 'experimental_features') = 'array'
                                                 then u.raw_app_meta_data -> 'experimental_features' else '[]'::jsonb end) as f
           union select new.feature) s))
      where u.id = new.user_id;
    elsif new.status = 'revoked' or (new.status = 'denied' and old.status = 'approved') then
      update auth.users u set raw_app_meta_data = coalesce(u.raw_app_meta_data, '{}'::jsonb) || jsonb_build_object('experimental_features',
        (select coalesce(jsonb_agg(f), '[]'::jsonb) from jsonb_array_elements_text(case when jsonb_typeof(u.raw_app_meta_data -> 'experimental_features') = 'array'
                                                 then u.raw_app_meta_data -> 'experimental_features' else '[]'::jsonb end) f where f <> new.feature))
      where u.id = new.user_id;
    end if;
  end if;
  return new;
end $$;
revoke all on function public.apply_access_decision() from public, anon, authenticated;
drop trigger if exists access_requests_decide on public.access_requests;
create trigger access_requests_decide before update on public.access_requests for each row execute function public.apply_access_decision();
