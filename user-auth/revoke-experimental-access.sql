-- Take every invite-only feature away from one account.
-- Run: supabase db query --linked -f user-auth/revoke-experimental-access.sql
-- The feature switches itself off the next time that person's app can reach the server.

update auth.users
set raw_app_meta_data = raw_app_meta_data - 'experimental_features'
where lower(email) = lower('vedant@scorekeeper.com');
