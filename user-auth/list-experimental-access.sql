-- Who has invite-only features right now.
-- Run: supabase db query --linked -f user-auth/list-experimental-access.sql

select email, raw_app_meta_data -> 'experimental_features' as features
from auth.users
where raw_app_meta_data ? 'experimental_features'
order by email;
