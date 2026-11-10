-- In-app feedback (About us > Give us feedback): the sender's email, a 1-10 rating and a message.
-- Viewers have no account, so submissions go through an RPC callable by anyone. Nobody can read the
-- table through the API (RLS on, no policies): read it in the Supabase dashboard / with the service role.
create table if not exists public.feedback (
  id          uuid primary key default gen_random_uuid(),
  email       text not null check (length(email) between 5 and 254),
  rating      int  not null check (rating between 1 and 10),
  message     text not null check (length(message) between 1 and 2000),
  app_version text,
  created_at  timestamptz not null default now()
);
create index if not exists feedback_created on public.feedback (created_at desc);
alter table public.feedback enable row level security;

create or replace function public.submit_feedback(p_email text, p_rating int, p_message text, p_app_version text default null)
returns void
language plpgsql security definer set search_path = public as $$
declare
  e text := lower(trim(coalesce(p_email, '')));
  m text := trim(coalesce(p_message, ''));
begin
  if e !~ '^[^@\s]+@[^@\s]+\.[^@\s]+$' or length(e) > 254 then raise exception 'Enter a valid email address.'; end if;
  if p_rating is null or p_rating not between 1 and 10 then raise exception 'Choose a rating from 1 to 10.'; end if;
  if m = '' then raise exception 'Tell us a little about your experience or idea.'; end if;
  if length(m) > 2000 then raise exception 'Please keep your message under 2000 characters.'; end if;
  -- crude spam guard: at most 5 submissions per email per hour
  if (select count(*) from public.feedback where email = e and created_at > now() - interval '1 hour') >= 5 then
    raise exception 'You have sent a lot of feedback recently. Please try again later.';
  end if;
  insert into public.feedback (email, rating, message, app_version)
  values (e, p_rating, m, left(p_app_version, 40));
end $$;

grant execute on function public.submit_feedback(text, int, text, text) to anon, authenticated;
