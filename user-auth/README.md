# user-auth

Handy SQL for invite-only (experimental) features. Run a file with
`supabase db query --linked -f user-auth/<file>.sql`, or paste it into the Supabase SQL editor.
Each file does one thing, so running one never runs another by mistake. Edit the email inside first.

| File | What it does |
|---|---|
| `grant-experimental-access.sql` | Gives one account demo mode directly, without a request |
| `revoke-experimental-access.sql` | Takes it away again |
| `list-experimental-access.sql` | Shows who has it |
| `review-access-requests.sql` | Lists requests waiting for you (read-only) |
| `approve-access-request.sql` | Approves a waiting request |
| `deny-access-request.sql` | Declines a waiting request, with a note the person sees |

## Answering requests in the Supabase dashboard

A signed-in person who tries to switch on Demo mode (Settings, Experimental features) is asked for a reason and a description. The request lands in the `access_requests` table.

1. Open the Supabase dashboard, then Table Editor, then `access_requests`.
2. Filter `status` = `pending`. Read `reason` and `description`.
3. Open the row and change `status`:
   - `approved` gives them the feature,
   - `denied` declines it (put a short message in `admin_note`; the person sees it),
   - `revoked` (on an approved row) takes the feature away later.

Changing the status is all it takes: a database trigger updates the person's account for you. They see the result the next time they open Settings with an internet connection.
