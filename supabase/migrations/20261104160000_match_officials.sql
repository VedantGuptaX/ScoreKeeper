-- Names for the match report: the referee and the assistants (visible to the referee, assistants and admins of that match).
create or replace function public.match_officials(p_match uuid)
returns table(role text, email text)
language plpgsql security definer set search_path = public as $$
begin
  if not (exists (select 1 from public.matches where id = p_match and referee_id = auth.uid())
          or public.is_assistant(p_match) or public.is_admin()) then
    raise exception 'Not allowed';
  end if;
  return query
    select 'Referee'::text, p.email from public.matches m join public.profiles p on p.id = m.referee_id where m.id = p_match
    union all
    select 'Assistant referee'::text, p.email from public.match_assistants a join public.profiles p on p.id = a.user_id
      where a.match_id = p_match;
end $$;
revoke all on function public.match_officials(uuid) from public, anon;
grant execute on function public.match_officials(uuid) to authenticated;
