-- Penalty kicks can be reverted too (mistaken tap): the shoot-out score and round are recomputed.
create or replace function public.delete_event(p_kind text, p_event uuid) returns void language plpgsql as $$
declare mid uuid; g public.goal_events; pe public.penalty_events; a int; b int;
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
  elsif p_kind = 'penalty' then
    select * into pe from public.penalty_events where id = p_event;
    if not found then raise exception 'Penalty kick not found'; end if;
    perform public._owned_match(pe.match_id);
    delete from public.penalty_events where id = p_event;
    select count(*) filter (where side = 'A' and is_goal), count(*) filter (where side = 'B' and is_goal)
      into a, b from public.penalty_events where match_id = pe.match_id;
    update public.matches set team_a_penalty_score = a, team_b_penalty_score = b,
      penalty_shootout_total_shots = (select count(*) from public.penalty_events where match_id = pe.match_id),
      current_penalty_round = coalesce((select max(c) from (select count(*) c from public.penalty_events where match_id = pe.match_id group by side) x), 0)
    where id = pe.match_id;
  else
    raise exception 'Unknown event type';
  end if;
end $$;
grant execute on function public.delete_event(text, uuid) to authenticated;
