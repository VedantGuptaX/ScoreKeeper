-- Demo data for UI development. Remove with: delete from public.matches where match_name like '[Demo]%';
with ref as (select id from public.profiles order by created_at limit 1),
m as (
  insert into public.matches (referee_id, match_name, location, total_duration_minutes, status, period,
    current_time_seconds, clock_running, clock_started_at, team_a_name, team_b_name, team_a_score, team_b_score)
  select ref.id, v.* from ref, (values
   ('[Demo] City League - Final','Main Stadium',90,'LIVE'::match_status,1::smallint,2040::bigint,true,now(),'Eagles','Sharks',2,1),
   ('[Demo] District Semifinal','City Arena',90,'HALFTIME',1,2700,false,null,'Lions','Tigers',1,1),
   ('[Demo] Junior League','Field B',60,'UPCOMING',0,0,false,null,'Wolves','Bears',0,0),
   ('[Demo] Friendly Cup','Community Park',70,'FINISHED',2,4200,false,null,'Stars','Comets',3,1)
  ) as v(a,b,c,d,e,f,g,h,i,j,k,l) returning id, match_name, team_a_name
)
insert into public.goal_events (match_id, side, player_name, match_time_seconds)
select id, s.side::team_side, s.pl, s.t from m, (values ('A','#9 Rahul',420),('B','#7 Imran',1080),('A','#10 Arjun',1740)) as s(side,pl,t)
where m.match_name like '%Final';
insert into public.card_events (match_id, side, card_type, player_name, match_time_seconds)
select id,'B','YELLOW','#4 Dev',1500 from public.matches where match_name like '%Final';
insert into public.substitution_events (match_id, side, player_in_name, player_out_name, match_time_seconds)
select id,'A','#14 Kabir','#11 Sam',1900 from public.matches where match_name like '%Final';
