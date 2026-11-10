-- Approve a person's waiting request. A database trigger then adds the feature to their account.
-- Run: supabase db query --linked -f user-auth/approve-access-request.sql   (change the email first)
-- The same thing in the dashboard: Table Editor > access_requests > open the row > set status to approved.
-- The person sees it the next time they open Settings with a connection.

update public.access_requests
set status = 'approved'
where lower(email) = lower('someone@example.com') and feature = 'demo_mode' and status = 'pending';
