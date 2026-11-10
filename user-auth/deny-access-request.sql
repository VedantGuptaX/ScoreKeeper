-- Decline a person's waiting request. Settings shows them the note, and they may ask again.
-- Run: supabase db query --linked -f user-auth/deny-access-request.sql   (change the email and the note first)
-- Dashboard: Table Editor > access_requests > open the row > set status to denied and fill in admin_note.

update public.access_requests
set status = 'denied', admin_note = 'Not needed for your role right now.'
where lower(email) = lower('someone@example.com') and feature = 'demo_mode' and status = 'pending';
