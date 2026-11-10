# ScoreKeeper

Live scores for local football. Anyone can follow a match without an account. Referees sign in to host a match and run it from kick-off to full time.

## Features

**Viewers (no account)**
- Home list with live, upcoming and finished matches. Live cards show a minute bar and the latest goal or card. Upcoming matches show their kick-off time and a countdown.
- Match page with scoreboard, scorers, timeline, lineups, stats and match info.
  - Timeline can be read as icons (Events) or as sentences (Commentary), such as "Goal! #9 Rahul scores for Eagles."
  - Stats compares the two teams on goals, cards, saves and substitutions, and lists the top performers.
- Share a match: the score as text with a link and the match ID, or the highlights image once it is over.
- Search by team name or match ID.
- Follow a match, a team or a player (from the lineup) to get push alerts. A pop-up says what you will receive.
  - Team: a notification when a new match is set up for it, then kick-off, goals, cards and full time.
  - Player: a notification when the player is added to a match, then that match's kick-off, goals, cards and full time.
- Following screen in the profile menu lists your teams, players and matches, each with Unfollow.
- Choose which alerts you get in Settings: goals, cards, kick-off and full time, new matches and reminders.
- Home-screen widget with the live score of a match you follow. Add it from Settings.
- Save highlights as one tall image.
- Scores are shown 30 seconds behind the referee, so a mistaken tap can be reverted.

**Referees**
- Host a match, set an optional kick-off time and formations, manage the roster and edit the lineup.
- Run the clock, goals, cards, substitutions, added time, extra time and penalty shoot-outs.
- Cancel and reinstate a match.
- Assistant referees can join with a code and log events.
- Actions are queued while offline and sent when the signal returns.

**Players**
- Join a match with a code and no account.

**App**
- Demo mode with simulated matches that works offline. It is an invite-only experimental feature (see below).
- Silent notifications: alerts still arrive but without sound, vibration or pop-up.
- Dark and light themes.
- Feedback from About us: email, a 1 to 10 rating and a message.

Matches are deleted permanently 3 days after they finish.

## Tech stack

- Kotlin, Jetpack Compose (Material 3), Hilt, Navigation Compose
- Supabase: Postgres with row level security and SQL functions, Auth, Realtime, Storage, Edge Functions
- Firebase Cloud Messaging for push alerts
- WorkManager for background sync of the offline queue
- Min SDK 24, target SDK 35

## Project layout

```
app/src/main/java/com/dev/scorekeeper/
  data/         models, repositories, offline queue, push
  ui/           viewer, referee, join, menu, auth, common, theme
  navigation/   routes and nav host
supabase/
  schema.sql    base schema
  migrations/   changes to the schema, applied in filename order
  functions/    send-push Edge Function
  seed_demo.sql optional demo rows for UI work
```

## Setup

1. Install Android Studio and JDK 11 or newer. Create a Supabase project and a Firebase project.
2. Create a `.env` file in the repo root (it is git-ignored):
   ```
   SUPABASE_URL=https://your-project.supabase.co
   SUPABASE_ANON_KEY=your-anon-key
   DEMO_MODE_DEFAULT=false
   ```
   Set `DEMO_MODE_DEFAULT=true` in your own developer builds to have demo mode available and on by default. Released builds should leave it `false`.
3. Put your Firebase `google-services.json` in `app/`.
4. Set up the database. Run `supabase/schema.sql`, then every file in `supabase/migrations/` in filename order. Use the Supabase SQL editor, or with the CLI:
   ```
   supabase db query --linked -f supabase/migrations/<file>.sql
   ```
   The push cron migration (`20261104130000_push_cron.sql`) contains a project URL and anon key. Change both to your own before running it. The kick-off reminder job uses `pg_cron` too, so enable that extension first.
5. Deploy the `send-push` Edge Function and give it the secret `FCM_SERVICE_ACCOUNT` (the Firebase service account JSON).
6. Build and install:
   ```
   ./gradlew installDebug
   ```

A developer build with `DEMO_MODE_DEFAULT=true` needs none of the backend steps, so you can try the app with only steps 1 to 3 and 6.

## Invite-only (experimental) features

Some features are switched on per account by an admin and cannot be turned on by users or referees. Today that is **demo mode**. Guests never have it.

**How a person gets it.** A signed-in person who tries to switch Demo mode on (Settings, Experimental features) gets a pop-up asking for a reason and a description. The request is saved in the `access_requests` table by the `request_access` function. You answer it in the Supabase dashboard (Table Editor, `access_requests`): change the row's `status` to `approved`, `denied` (add an `admin_note`) or, later, `revoked`. A database trigger then grants or removes the feature on the person's account. They see the result next time they open Settings with a connection. People can only read their own requests; they cannot change or delete any.

**How the grant is stored.** As a list of feature names in the account's Supabase *app metadata* under `experimental_features`. App metadata can only be written with admin rights, so a signed-in user cannot give it to themselves. The app reads it after sign-in and each time it starts, and keeps a copy on the phone so a granted tester can still use it offline. If the grant is removed, the feature turns itself off the next time the app can reach the server.

**Ready-made SQL** is in the `user-auth/` folder: grant directly, revoke, list, review and approve or deny requests. See `user-auth/README.md`. For example, to grant demo mode straight to one account without a request:

```sql
update auth.users
set raw_app_meta_data = coalesce(raw_app_meta_data, '{}'::jsonb)
  || jsonb_build_object('experimental_features', '["demo_mode"]'::jsonb)
where lower(email) = lower('vedant@scorekeeper.com');
```

That statement replaces the account's whole feature list, so if it already has other features, include them in the array.

## How it works

- **Viewer delay.** Viewers never read the live tables. They call `viewer_*` SQL functions that return the match as it was 30 seconds ago. The delay is set in `viewer_delay_seconds()` and mirrored by `VIEWER_DELAY_SECONDS` in the app.
- **Push alerts.** Every alert has a kind (goal, card, status or match). Each phone stores which kinds it wants, and the server skips the rest. A cron job queues a reminder 15 minutes before a match's kick-off time. Follows (match, team or player) are stored against the phone's push token. Database triggers queue alerts, including new matches for followed teams and followed players joining a match. A cron job calls `send-push` every 30 seconds, and the app builds each notification itself from the data message. Anything followed from a demo match stays on the phone.
- **Widget.** The widget shows the most important match you follow (live first, then the next kick-off, then the latest result). It refreshes when an alert arrives, every 15 minutes, and when you tap the refresh arrow.
- **Silent notifications.** Muting uses a second, low-importance notification channel. The setting is read when an alert arrives.
- **Feedback.** The app calls `submit_feedback`. The `feedback` table has no read access through the API, so read submissions in the Supabase dashboard.

## Useful commands

```
./gradlew :app:compileDebugKotlin   check that the code compiles
./gradlew installDebug              build and install on a connected device
```
