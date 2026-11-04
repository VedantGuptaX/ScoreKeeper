-- A player who has been sent off (red card, including a second yellow) is out of the match:
-- they cannot score, assist, make a save, take a shoot-out kick, receive another card, or be substituted
-- (on or off). The rule is derived from the card events, so reverting the red card frees the player again.

create or replace function public.is_sent_off(p_match uuid, p_side team_side, p_player_id uuid, p_player_name text)
returns boolean language sql stable as $$
  select exists (
    select 1 from public.card_events c
    where c.match_id = p_match and c.side = p_side and c.card_type = 'RED'
      and (
        (p_player_id is not null and c.player_receiver_id = p_player_id)
        or (p_player_name is not null and c.player_name = p_player_name
            and (p_player_id is null or c.player_receiver_id is null or c.player_receiver_id = p_player_id))
      )
  )
$$;

create or replace function public.add_goal(
  p_match uuid, p_side team_side, p_player_name text default null, p_own_goal boolean default false,
  p_player_id uuid default null, p_assist_id uuid default null, p_assist_name text default null
) returns public.goal_events language plpgsql as $$
declare m public.matches; ev public.goal_events; scorer_side team_side;
begin
  m := public._owned_match(p_match);
  if m.status <> 'LIVE' then raise exception 'Goals can only be scored while the match is live'; end if;
  -- for an own goal the scorer belongs to the opposing team of the one credited
  scorer_side := case when p_own_goal then (case when p_side = 'A' then 'B' else 'A' end)::team_side else p_side end;
  if public.is_sent_off(p_match, scorer_side, p_player_id, p_player_name) then
    raise exception '% has been sent off and cannot score', coalesce(p_player_name, 'This player');
  end if;
  if not p_own_goal and public.is_sent_off(p_match, p_side, p_assist_id, p_assist_name) then
    raise exception '% has been sent off and cannot assist', coalesce(p_assist_name, 'This player');
  end if;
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
  if public.is_sent_off(p_match, p_side, p_player_id, p_player_name) then
    raise exception '% has already been sent off and cannot receive another card', coalesce(p_player_name, 'This player');
  end if;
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
declare m public.matches; ev public.substitution_events;
begin
  m := public._owned_match(p_match);
  if m.status not in ('LIVE','HALFTIME') then raise exception 'Substitutions only during play or at half time'; end if;
  if public.is_sent_off(p_match, p_side, p_out_id, p_out) then
    raise exception '% has been sent off and cannot be substituted', coalesce(p_out, 'This player');
  end if;
  if public.is_sent_off(p_match, p_side, p_in_id, p_in) then
    raise exception '% has been sent off and cannot come on', coalesce(p_in, 'This player');
  end if;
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
  if public.is_sent_off(p_match, p_side, p_player_id, p_player_name) then
    raise exception '% has been sent off and cannot make a save', coalesce(p_player_name, 'This player');
  end if;
  insert into public.save_events (match_id, side, player_id, player_name, match_time_seconds)
  values (p_match, p_side, p_player_id, p_player_name, public.match_elapsed(m)) returning * into ev;
  return ev;
end $$;

create or replace function public.add_penalty_kick(
  p_match uuid, p_side team_side, p_is_goal boolean, p_player_name text default null
) returns public.penalty_events language plpgsql as $$
declare m public.matches; ev public.penalty_events; st record; shot int; a int; b int;
begin
  m := public._owned_match(p_match);
  if m.status <> 'PENALTY_SHOOTOUT' then raise exception 'Match is not in a penalty shoot-out'; end if;
  select * into st from public.shootout_state(p_match);
  if st.decided then raise exception 'The shoot-out is already decided'; end if;
  if st.next_side <> p_side then raise exception 'It is the other team''s turn to kick'; end if;
  if public.is_sent_off(p_match, p_side, null, p_player_name) then
    raise exception '% has been sent off and cannot take a penalty', coalesce(p_player_name, 'This player');
  end if;
  select count(*) + 1 into shot from public.penalty_events where match_id = p_match and side = p_side;
  insert into public.penalty_events (match_id, side, is_goal, player_name, penalty_shot_number)
  values (p_match, p_side, p_is_goal, p_player_name, shot) returning * into ev;
  select count(*) filter (where side='A' and is_goal), count(*) filter (where side='B' and is_goal),
         count(*) filter (where side='A'), count(*) filter (where side='B')
    into a, b, shot, st.b_taken from public.penalty_events where match_id = p_match;
  update public.matches set team_a_penalty_score = a, team_b_penalty_score = b,
    penalty_shootout_total_shots = (select count(*) from public.penalty_events where match_id = p_match),
    current_penalty_round = greatest(shot, st.b_taken)
  where id = p_match;
  return ev;
end $$;

grant execute on all functions in schema public to authenticated;
grant execute on function public.match_elapsed(public.matches) to anon;
