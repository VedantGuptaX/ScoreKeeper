-- Every 30 s, ask the send-push Edge Function to deliver whatever alerts are due.
-- The anon key is the project's public key (it ships inside the app); the function itself holds the real secrets.
select cron.unschedule(jobid) from cron.job where jobname = 'send-push';
select cron.schedule('send-push', '30 seconds', $$
  select net.http_post(
    url := 'https://akiodegoywwwwpiectgb.supabase.co/functions/v1/send-push',
    headers := jsonb_build_object('Authorization', 'Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6ImFraW9kZWdveXd3d3dwaWVjdGdiIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTM1ODIzOTMsImV4cCI6MjEwOTE1ODM5M30.xNXOKqQdy3Zbm2dkphMVUuz6K7l33bzZZa0pLzQAYFY', 'Content-Type', 'application/json'),
    body := '{}'::jsonb, timeout_milliseconds := 20000)
$$);
