-- Requests waiting for your answer, oldest first. Read-only.
-- Run: supabase db query --linked -f user-auth/review-access-requests.sql
-- Or open Supabase Dashboard > Table Editor > access_requests and filter status = pending.

select created_at, email, feature, reason, description, id
from public.access_requests
where status = 'pending'
order by created_at;
