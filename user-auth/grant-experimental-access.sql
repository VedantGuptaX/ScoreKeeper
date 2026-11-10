-- Grant the invite-only "demo mode" feature to one account.
-- Run it in the Supabase SQL editor, or from the repo root:
--   supabase db query --linked -f user-auth/grant-experimental-access.sql
-- Change the email first if you are granting someone else. The person opens the app while online
-- (or signs out and in) and then sees Experimental features in Settings.
-- This REPLACES the account's whole feature list. If it already has other features, list them all in the array.

update auth.users
set raw_app_meta_data = coalesce(raw_app_meta_data, '{}'::jsonb)
  || jsonb_build_object('experimental_features', '["demo_mode"]'::jsonb)
where lower(email) = lower('vedant@scorekeeper.com');
