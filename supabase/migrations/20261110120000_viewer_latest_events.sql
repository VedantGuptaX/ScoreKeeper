-- Home screen: the latest goal or card of every match in progress, so a live card can show "what just happened".
-- Same rule as the other viewer_* functions: viewers see the match as it was viewer_delay_seconds() ago.
-- Returns a JSON array: [{match_id, kind: 'goal'|'card', side, player_name, match_time_seconds, is_own_goal, card_type}]
create or replace function public.viewer_latest_events() returns jsonb
language sql stable security definer set search_path = public as $$
  with cutoff as (select clock_timestamp() - make_interval(secs => public.viewer_delay_seconds()) as t)
  select coalesce(jsonb_agg(to_jsonb(x)), '[]'::jsonb) from (
    select m.id as match_id, e.kind, e.side, e.player_name, e.match_time_seconds, e.is_own_goal, e.card_type
    from public.matches m
    join lateral (
      select data from public.match_snapshots
      where match_id = m.id and at <= (select t from cutoff)
      order by at desc limit 1
    ) s on true
    join lateral (
      select * from (
        select 'goal'::text as kind, g.side::text as side, g.player_name, g.match_time_seconds,
               coalesce(g.is_own_goal, false) as is_own_goal, null::text as card_type, g.created_at
        from public.goal_events g where g.match_id = m.id and g.created_at <= (select t from cutoff)
        union all
        select 'card'::text, c.side::text, c.player_name, c.match_time_seconds,
               false, c.card_type::text, c.created_at
        from public.card_events c where c.match_id = m.id and c.created_at <= (select t from cutoff)
      ) u order by created_at desc limit 1
    ) e on true
    where s.data->>'status' in ('LIVE', 'HALFTIME', 'PENALTY_SHOOTOUT', 'FULLTIME_REGULAR', 'FULLTIME_EXTRA')
  ) x
$$;

grant execute on function public.viewer_latest_events() to anon, authenticated;
