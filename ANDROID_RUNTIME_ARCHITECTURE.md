# ScoreKeeper: Android runtime architecture

Scope: the working tree of `/Users/vedantgupta/StudioProjects/ScoreKeeper` as of 2026-11-10 (including uncommitted and untracked files), plus read-only catalog queries against the linked Supabase project.

Note: while this review was running, the repository owner committed the previously untracked files as commit `350064a` ("Add Following, stats, commentary, widget, kick-off times and APK") and edited `HomeScreen.kt`, `FollowingScreen.kt` and `Components.kt`. Line numbers for those files are approximate. That commit also added a binary `ScoreKeeper.apk` at the repository root (see S9).

> **Changes made after this review was written (2026-11-10).** The sections below describe the code as it was when the review ran. Three things have changed since:
>
> 1. **Demo mode is now an invite-only experimental feature.** It used to be a switch any user could flip in Settings. It now works only for a signed-in account whose Supabase *app metadata* contains `experimental_features: ["demo_mode"]`. App metadata can be written only with admin rights (SQL or the service role), never by the user, so the grant lives on the server and cannot be self-assigned the way a column in `profiles` could (see the `is_admin` finding in section 12). The app reads it after login and at app start (`AuthRepositoryImpl.refreshExperimentalAccess`, `data/ExperimentalAccess.kt`), caches it in the `settings` SharedPreferences under `experimental_features`, and `AppSettings.demoMode` is true only while the choice is on AND the grant is present. Guests never have it. Builds made with `DEMO_MODE_DEFAULT=true` (developer builds) keep demo mode. Everything the sections below say about what demo mode *does* (fully offline, simulated data, no server calls) is unchanged.
> 2. **The match counts were removed** from the Live, Upcoming and Finished headings, and the Live tab shows a plain red dot instead of a number.
> 3. **Search opens with an animation** (header cross-fade, field growing from the right, keyboard after a short delay). No data flow changed.
>
> 4. **Access requests.** A signed-in account that tries to switch on Demo mode is asked for a reason and a description. The app calls the server function `request_access` (`data/access/AccessRequestRepository.kt`), which writes a row to the new table `public.access_requests` (RLS on; the app's role can only read its own rows and cannot insert, update or delete). The admin answers in the Supabase dashboard by changing the row's `status`; the trigger `access_requests_decide` (`public.apply_access_decision`, SECURITY DEFINER) then updates `auth.users.raw_app_meta_data -> 'experimental_features'`. This path does not use `profiles.is_admin`. Migration: `supabase/migrations/20261110200000_access_requests.sql`. SQL helpers for the admin are in `user-auth/`.
>
> `ScoreKeeper.apk` in the repository root was rebuilt to include these changes; the copy committed earlier still has the old, user-switchable demo mode.

## How to read the evidence labels

| Label | Meaning |
|---|---|
| `VERIFIED[code]` | Read in Kotlin, Gradle or manifest source under `app/` |
| `VERIFIED[sql]` | Read only in a file under `supabase/` (the live database was not checked for this detail) |
| `VERIFIED[live]` | Confirmed against the live linked project with read-only `supabase db query --linked` against catalog views (`pg_policies`, `pg_proc` signatures and privileges, `pg_trigger`, `pg_extension`, `cron.job` name and schedule, `pg_publication_tables`, `information_schema`, `storage.buckets`). No application rows were selected. No function bodies were read live. |
| `VERIFIED[apk]` | Seen by listing the already-built debug APK (`unzip -l`) or its merged manifest |
| `INFERRED(basis)` | A deduction, with the basis stated |
| `UNKNOWN` | Cannot be determined from the workspace |

No secret value appears in this document. Secrets are referred to by file and variable name only.

---

## 1. Executive summary

- ScoreKeeper is a native Android app (Kotlin, Jetpack Compose, single Gradle module `:app`, `applicationId = com.dev.scorekeeper`). Everything that runs on the phone is the UI, view models, repositories, an offline queue and a home-screen widget. `VERIFIED[code]`
- There is no custom backend server in the repository, and no backend is packaged in the APK. The "backend" is a managed Supabase project (Postgres with PostgREST, GoTrue Auth, Realtime, Storage, Edge Functions, `pg_cron`, `pg_net`) plus SQL functions and one Deno Edge Function, `send-push`. `VERIFIED[code]` `VERIFIED[sql]` `VERIFIED[live]`
- The phone never connects to Postgres directly. It speaks HTTPS and WebSocket to `https://<project-ref>.supabase.co` through the `supabase-kt` SDK. Every business rule (football rules, the 30 second viewer delay, idempotent offline replay, push queuing) is enforced inside Postgres. `VERIFIED[code]` `VERIFIED[sql]`
- The app is "mostly online". It has no local database and no cache of match data. Viewers need a connection to see anything (except Demo mode, which is simulated and fully offline). Referees have a real offline write-queue for in-match actions, but cannot start offline. `VERIFIED[code]`
- The most serious finding is a privilege-escalation hole in the live database: the `profiles` table lets any signed-in user update their own row, including the `is_admin` column, and `is_admin` unlocks admin policies on every match table. This is confirmed by catalog metadata (policy has no `WITH CHECK`; column `UPDATE` is granted to `authenticated`). It was not exploited. See finding S1. `VERIFIED[live]`
- Other significant issues: player photos in a public bucket are never deleted (contradicting the 3-day retention promise); anonymous RPCs accept unvalidated photo URLs and unbounded names; join codes are 6 characters with no throttling; the app is distributed as a non-minified, unsigned-config build with Auto Backup left at template defaults; viewer polling is not lifecycle-aware.
- Facts that need the Supabase and Firebase dashboards: plan, Edge Function deployment state and secrets, Auth settings (email confirmation, sign-up policy), Firebase API-key restrictions, Play Store setup, CI/CD. These are `UNKNOWN` from the workspace.

---

## 2. Actual project architecture

### 2.1 Build and configuration (`VERIFIED[code]` unless noted)

| Item | Value | Source |
|---|---|---|
| Modules | One: `:app` | `settings.gradle.kts` |
| Plugins | `com.android.application` 8.13.2, `kotlin-android` 2.0.21, `kotlin-compose`, Hilt 2.56.2, `google-services` 4.4.2, `kotlin("plugin.serialization")` 2.0.21, `kapt` | `gradle/libs.versions.toml`, `app/build.gradle.kts` |
| SDK | `compileSdk 35`, `minSdk 24`, `targetSdk 35`, `versionCode 1`, `versionName "1.0"` | `app/build.gradle.kts` |
| BuildConfig fields | `SUPABASE_URL`, `SUPABASE_ANON_KEY`, `DEMO_MODE_DEFAULT` (all read from the root `.env` by a small parser at the top of `app/build.gradle.kts`), plus the standard fields | `app/build.gradle.kts` ~L16-L37 |
| Release config | `isMinifyEnabled = false`; ProGuard file referenced but contains only comments; no `signingConfigs` block; no keystore tracked in git | `app/build.gradle.kts` ~L40-L46 |
| Backend-related deps | `supabase-kt` BOM 3.0.3: `auth-kt`, `postgrest-kt`, `realtime-kt`, `storage-kt`; `ktor-client-okhttp` 3.0.3 (needed for WebSockets); `kotlinx-serialization-json` 1.7.3; `kotlinx-datetime` 0.6.1 | `app/build.gradle.kts` |
| Other deps | Compose BOM 2024.09.00 with Material3 and icons-extended; Navigation Compose 2.9.0; Hilt + `hilt-navigation-compose`; WorkManager 2.9.1; Coil Compose 2.7.0; Firebase BoM 33.7.0 with `firebase-messaging` only | `app/build.gradle.kts` |
| Not present | Room, Retrofit, DataStore, Firebase Analytics, Crashlytics, any crash reporter, any CI configuration (`.github`, Fastlane, Jenkinsfile all absent) | grep of sources and gradle files |
| Tests | 7 JVM unit-test files with 45 `@Test` methods (model rules, `SyncEngine`, `OptimisticMatch`); one placeholder instrumented test | `app/src/test`, `app/src/androidTest` |
| Size | About 9,700 lines of Kotlin in `app/src/main/java/com/dev/scorekeeper` | `wc -l` |

`DEMO_MODE_DEFAULT` in the current `.env` is `false` (a non-secret boolean). `.env` is git-ignored and was never committed. `VERIFIED[code]`

### 2.2 Android code layout

```
com.dev.scorekeeper
  ScoreKeeperApp.kt        @HiltAndroidApp Application; starts OfflineSync
  MainActivity.kt          single @AndroidEntryPoint Activity, hosts Compose NavHost
  di/AppModule.kt          provides the singleton SupabaseClient (Auth, Postgrest, Realtime, Storage)
  di/RepositoryModule.kt   binds AuthRepository, MatchRepository -> SwitchingMatchRepository
  navigation/              AppRoutes, AppNavHost (deep links scorekeeper://match/{id}, scorekeeper://join/{code})
  data/repository/         MatchRepository (interface), MatchRepositoryImpl (Supabase), DemoMatchRepository (simulated),
                           SwitchingMatchRepository (chooses per Demo setting), AuthRepositoryImpl
  data/offline/            OfflineQueue (file), SyncEngine (ordered sender), OfflineSync (network callback + clock offset),
                           SyncWorker + SyncScheduler (WorkManager), OptimisticMatch (on-screen simulation), QueuedOp
  data/push/               FollowRepository (FCM token + follows + alert prefs), PushService (FirebaseMessagingService)
  data/feedback/           FeedbackRepository
  data/model/              serializable models and local football rules (clock, formations, shootout, sent-off)
  data/AppSettings.kt      SharedPreferences "settings": demo, dark theme, silent notifications
  ui/                      viewer, referee, join, auth, menu, common, theme (Compose screens + @HiltViewModel classes)
  widget/ScoreWidget.kt    AppWidgetProvider, WorkManager worker, updater
```

Important distinction: the classes named `*Repository` are client-side data-access classes running in the app process. They are not a server. `MatchRepositoryImpl` is the thing that turns UI intents into Supabase HTTP calls. `VERIFIED[code]`

### 2.3 The manifest (`app/src/main/AndroidManifest.xml`, `VERIFIED[code]`)

| Item | Detail |
|---|---|
| Permissions declared | `INTERNET`, `ACCESS_NETWORK_STATE`, `POST_NOTIFICATIONS` |
| Permissions added by libraries (merged manifest of the debug APK) | `WAKE_LOCK`, `com.google.android.c2dm.permission.RECEIVE`, `RECEIVE_BOOT_COMPLETED`, `FOREGROUND_SERVICE`, plus a signature-level `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` (`VERIFIED[apk]`) |
| Activity | `.MainActivity` (exported, `singleTop`, launcher, plus a `VIEW` and `BROWSABLE` filter for the custom scheme `scorekeeper://`) |
| Services | `.data.push.PushService` (not exported, `com.google.firebase.MESSAGING_EVENT`) |
| Receivers | `.widget.ScoreWidgetProvider` (not exported, `APPWIDGET_UPDATE`) |
| Providers | `androidx.core.content.FileProvider` (authority `${applicationId}.fileprovider`, not exported, paths `cache/reports/` and `cache/share/`) |
| Widget metadata | `res/xml/score_widget_info.xml`: 4x2 cells, resizable, `updatePeriodMillis=1800000` |
| Backup | `allowBackup="true"`; `res/xml/backup_rules.xml` and `res/xml/data_extraction_rules.xml` are the unedited Android Studio templates with every include/exclude commented out |
| Network security | No `networkSecurityConfig`, no `usesCleartextTraffic` attribute. With `targetSdk 35` cleartext HTTP is blocked by platform default. The configured URL scheme is `https`. |
| Foreground service | The app does not declare or start its own; app code never calls `setForeground` (grep) |

### 2.4 The backend that exists in the workspace

There is no server code beyond SQL and one Edge Function. `VERIFIED[sql]` `VERIFIED[live]`

| Path | What it is |
|---|---|
| `supabase/schema.sql` | Original base schema. It is stale and not runnable as-is: it has stray characters on L104 (`set null,/`) and L152 (`end loop;c`), a smaller `match_status` enum, and no secrets, snapshots or push tables. Treat the migrations plus the live database as the real schema. |
| `supabase/migrations/*.sql` | 20 migrations (2026-11-02 to 2026-11-10). Six were untracked in git when this review started (and were committed in `350064a` during it): `...assistant_referees`, `...match_officials`, `...feedback`, `...viewer_latest_events`, `...follow_players_new_match_alerts`, `...kickoff_and_alert_choices`. Their effects are present in the live catalog (for example `devices.alert_prefs`, `matches.kickoff_at`, `kickoff_reminders`), so they have been applied. |
| `supabase/functions/send-push/index.ts` | Deno Edge Function that claims due alerts and sends them through FCM. |
| `supabase/seed_demo.sql` | Optional demo rows. It inserts into columns (`player_name` on events, `period`, `clock_running`) that only exist after migrations, so it must run after them. |
| `supabase/config.toml` | Does not exist. Function settings (for example JWT verification) and local Supabase config are not in source control. |
| `supabase/.temp/*` | CLI link cache, tracked in git: project ref, organization id, pooler host, component versions. `pooler-url` holds a host and user but no password (checked by pattern, value not printed). |

Live backend component versions cached by the CLI in `supabase/.temp` (`INFERRED`: last values the CLI saw): Postgres 17.11, PostgREST v14.18, GoTrue v2.197.0, Storage v1.80.2. The pooler host in `supabase/.temp/pooler-url` is in AWS `ap-southeast-2`, so the project is `INFERRED` to be hosted there. A code comment at `MatchRepositoryImpl` ~L118 ("the project is far away; latency adds up") is consistent with that.

### 2.5 Live database inventory (`VERIFIED[live]`)

- Tables in `public` (18, all with RLS enabled): `profiles`, `matches`, `players`, `goal_events`, `card_events`, `substitution_events`, `penalty_events`, `save_events`, `match_secrets`, `player_secrets`, `match_assistants`, `match_snapshots`, `referee_ops`, `devices`, `follows`, `push_outbox`, `kickoff_reminders`, `feedback`.
- Extensions: `pg_cron` 1.6.4, `pg_net` 0.20.4, `pgcrypto`, `supabase_vault` 0.3.1, `uuid-ossp`, `pg_stat_statements`, `plpgsql`.
- Cron jobs (name and schedule only): `send-push` every 30 seconds; `kickoff-reminders` every minute (`* * * * *`); `purge-expired-matches` every 15 minutes. All active.
- Realtime publication `supabase_realtime`: `matches`, `players`, `goal_events`, `card_events`, `substitution_events`, `penalty_events`, `save_events` (plus Realtime's own partitioned message tables).
- Storage: one bucket `player-photos`, public, 2,097,152 byte limit, allowed MIME `image/jpeg`, `image/png`, `image/webp`. The only policy on `storage.objects` is an `INSERT` policy for roles `anon` and `authenticated` on that bucket.
- Triggers: on `matches` (`matches_set_code`, `matches_expiry`, `matches_touch`, `matches_snapshot`, `matches_create_secret`, `matches_new_alert`, `matches_alerts`), on `card_events` (`cards_alerts`), on `players` (`players_follow_alert`, `players_lock_side_trg`), on `auth.users` (`on_auth_user_created` creates the profile).

---

## 3. My assumptions versus actual implementation

| # | Assumption | Verdict | Evidence |
|---|---|---|---|
| 1 | The frontend is packaged in an APK or AAB | Right | `VERIFIED[code]` AGP application plugin. `VERIFIED[apk]` `app/build/outputs/apk/debug/app-debug.apk` exists (24,094,278 bytes, `debuggable=true`). No AAB or release output exists in the workspace. Whether a release AAB was ever built is `UNKNOWN`. |
| 2 | Installing from Google Play puts the frontend on the phone | Right in general, unverifiable here | Standard Play behaviour (`INFERRED`). Nothing in the workspace shows a Play listing, signing config (`signingConfigs` absent) or release pipeline, so whether the app is published is `UNKNOWN`. Sideloading the APK or `installDebug` produces the same on-device result. |
| 3 | It runs on the phone's CPU, RAM and storage | Right | `VERIFIED[code]` Compose UI, view models, `SyncEngine`, PDF and PNG generation (`MatchReport.kt`, `HighlightsImage.kt`) all run in the app process. `VERIFIED[apk]` classes are DEX for ART. |
| 4 | The backend might be packaged inside the APK and run locally | Wrong | `VERIFIED[apk]` The APK contains DEX, resources, `resources.arsc`, Firebase and OkHttp metadata, and only one native library (`libandroidx.graphics.path.so`, for four ABIs). No `assets/` directory, no `.db`, `.sql`, `.js`, or server binary. `VERIFIED[code]` `supabase-kt` is a client SDK. The repositories are client-side code, not a server. |
| 5 | A local backend might process requests and talk to a remote database | Wrong as stated; the real shape is different | There is no local backend. The app talks directly over HTTPS to Supabase's managed PostgREST, Auth, Storage and Realtime (`AppModule.kt`). Those managed services translate calls into SQL. Rules are executed by SQL functions (`referee_op`, `viewer_*`) inside Postgres. `VERIFIED[code]` `VERIFIED[sql]` `VERIFIED[live]` |
| 6 | Fetched data, API responses and app-generated data are sent back to the server | Partly right | Fetched data and responses are not sent back (reads are one-way). App-generated or user-entered data is sent: referee credentials, hosted-match fields, roster edits, queued referee actions with the tap time, player-join details and photos, FCM token, follows, alert preferences, feedback with email. Kept local only: theme, demo flag, silent-notification flag, server-clock offset, widget snapshot, generated PDFs and PNGs. Note: alert preferences are stored in both places by design (`FollowRepository.setAlert`). `VERIFIED[code]` |
| 7 | The database may be hosted remotely | Right | `VERIFIED[live]` the linked Supabase project answered catalog queries. `VERIFIED[code]` the app has no database driver and no Room. |
| 8 | Unsure which operations happen locally, on a backend, or on the database server | Answered | See sections 4 and 9. Short version: rendering, formatting, clock arithmetic, search filtering, queue ordering, and file generation are local. Authentication, authorization, football-rule enforcement, snapshots, delay, alert queuing, retention and push fan-out are server side (GoTrue, Postgres, Edge Function). |
| 9 | Does it work without internet, and what is stored locally | Partly | Demo mode works fully offline for viewing. Real viewer data does not (no cache). Referees can queue in-match actions offline but cannot load or set up a match offline. Local stores: SharedPreferences files, one JSON file, the WorkManager internal database, cache files. See sections 9 and 10. |

---

## 4. Component-by-component runtime locations

Where each part runs. "Device" means the phone. "Managed cloud" means Supabase-operated infrastructure. "Third party" means Google or another outside service.

| Component | Technology | Location where it executes | CPU/RAM used | Storage location | Communication |
|---|---|---|---|---|---|
| Android frontend | Kotlin app in one process, installed from APK or Play (AAB) | Device | Phone CPU and RAM; DEX run by ART | Code in the installed package (read-only); data in the app-private data directory | HTTPS and WebSocket to Supabase; FCM via Google Play services |
| UI rendering | Jetpack Compose + Material3 (`MainActivity`, `ui/`) | Device | Phone CPU and GPU; 1 s ticker in `rememberNow` (`MatchUi.kt` ~L122) | None | In-process |
| Widget rendering | `RemoteViews` built by `ScoreWidgetUpdater.render` | Built in the app process, drawn by the launcher process | Small | SharedPreferences `score_widget` | Launcher IPC |
| Business logic (client part) | Match clock minute (`Match.elapsedSeconds`, `minuteLabel`), search filter, `OptimisticMatch`, `SyncEngine` ordering, event ordering `inMatchOrder`, formatting, PDF and PNG building | Device | Phone CPU and RAM | Cache directory for generated files | In-process |
| Business logic (authoritative part) | SQL functions (`referee_op`, `set_match_status`, `add_goal`, ...) and triggers | Database server (Supabase managed Postgres) | Supabase DB compute | Postgres tables | Called by PostgREST |
| ViewModels | Hilt `@HiltViewModel` (`HomeViewModel`, `MatchDetailViewModel`, `ManageViewModel`, `AuthViewModel`, ...) | Device | RAM only (StateFlow state) | None; lost on process death | In-process |
| Repository layer | `MatchRepositoryImpl`, `AuthRepositoryImpl`, `FollowRepository`, `FeedbackRepository`, `DemoMatchRepository` | Device (client code, not a backend) | Phone | None, except `FollowRepository` prefs | Calls the API client |
| API client | `SupabaseClient` over Ktor OkHttp (`AppModule.kt`) | Device | Phone; OkHttp thread pool, one WebSocket when a referee screen is open | In-memory | HTTPS and WSS to `<project-ref>.supabase.co` |
| Authentication | Supabase Auth (GoTrue), email and password | Managed cloud (service); client keeps the session | Supabase Auth compute; trivial on phone | Server: `auth.users`. Phone: session JSON in SharedPreferences under the key `sb-<url>-session` (`INFERRED`: from `createDefaultSettingsKey` in the `auth-kt` 3.0.3 sources and the packaged `SettingsInitializer`) | `/auth/v1/*` |
| Backend API | PostgREST (REST and RPC) | Managed cloud | Supabase compute | n/a | `/rest/v1/*` |
| Database | Postgres 17 with RLS, 18 tables, SQL functions, triggers | Database server (managed) | Supabase DB | Supabase volumes | Reached only through PostgREST, GoTrue, Realtime, Storage and Edge Function; never directly by the app |
| Realtime | Supabase Realtime (`postgres_changes`) | Managed cloud | Supabase | None (reads WAL) | WebSocket, used only by referee screens |
| Caching | Coil default in-memory and disk image cache; in-memory `StateFlow`; `follows` and widget snapshot prefs | Device | Phone RAM and a little storage | Coil cache under the app cache directory (`INFERRED`: library default, no custom `ImageLoader` found) | n/a |
| Server-side caching | None found in code or SQL | UNKNOWN for CDN behaviour of public storage URLs | n/a | n/a | n/a |
| File storage (photos) | Supabase Storage bucket `player-photos` | Managed cloud | Supabase | Storage object store plus `storage.objects` rows in Postgres | `/storage/v1/*` |
| File storage (local files) | PDF report, share PNG in `cacheDir`; highlights PNG in `MediaStore` `Pictures/ScoreKeeper` (API 29 and up) or app external files (older) | Device | Phone | Cache and shared media | `FileProvider` and share intents |
| Push delivery service | Firebase Cloud Messaging | Third party (Google) | Google | Google | Edge Function to FCM HTTP v1; FCM to Play services on the phone |
| Push sender | Edge Function `send-push` (Deno) | Managed cloud (Supabase Edge Runtime) | Supabase | Reads secret `FCM_SERVICE_ACCOUNT` from function secrets | `pg_net` HTTP in; `oauth2.googleapis.com` and `fcm.googleapis.com` out |
| Push receiver | `PushService : FirebaseMessagingService` | Device (started by Play services on message) | Short bursts | Prefs `push`, `settings` | In-process |
| Background jobs (device) | WorkManager: `SyncWorker` ("referee-sync", needs network), `ScoreWidgetWorker` ("score_widget_refresh", 15 min, needs network); `ConnectivityManager` default network callback | Device | Android job scheduler decides | WorkManager's internal SQLite DB (`INFERRED`: Room is packaged via WorkManager, `VERIFIED[apk]` `androidx.room.MultiInstanceInvalidationService` in merged manifest) | In-process |
| Background jobs (server) | `pg_cron`: `send-push`, `kickoff-reminders`, `purge-expired-matches` | Database server | Supabase DB | Postgres | `pg_net` to the Edge Function |
| Third-party services | Firebase/FCM and Google Play services on device; Google OAuth token endpoint; `esm.sh` (Edge Function imports `@supabase/supabase-js@2.45.4` from it); Google Play (distribution, `UNKNOWN`) | Third party | n/a | n/a | HTTPS |

---

## 5. Android application execution lifecycle

### 5.1 Process start (cold start) `VERIFIED[code]` unless noted

1. Android forks the app process and creates the `Application`. Before `Application.onCreate`, content providers in the merged manifest initialise (`VERIFIED[apk]`): `FirebaseInitProvider` and `androidx.startup.InitializationProvider`, which runs `WorkManagerInitializer`, the two `supabase-kt` initializers (Auth, Storage), `com.russhwolf.settings.SettingsInitializer`, `ProcessLifecycleInitializer` and `ProfileInstallerInitializer`.
2. `ScoreKeeperApp` is `@HiltAndroidApp`. Hilt builds the singleton component and injects `OfflineSync` into the Application. That constructs `OfflineQueue`, which reads `files/offline_ops.json` synchronously in its initializer (`OfflineQueue.kt` ~L31, `load()`), and `RefereeOpApi`, which needs the singleton `SupabaseClient`. So the Supabase client is created during `Application.onCreate`.
3. `offlineSync.start()` (`OfflineSync.kt` ~L125): measures the server clock offset in the background, waits up to 60 s for the saved login to load, registers a `ConnectivityManager` default-network callback (never unregistered), kicks the sync engine, and schedules `SyncWorker` if work is pending.
4. The saved referee session loads asynchronously after the client is built (see the code comment at `OfflineSync.kt` ~L129). Token refresh is the SDK's job (`INFERRED`: `auth-kt` default behaviour).
5. `MainActivity` (`@AndroidEntryPoint`) injects `AppSettings` (reads SharedPreferences `settings`), sets the window background from the saved theme, then `setContent` builds `AppNavHost` with start destination `AppRoutes.Home`.
6. `HomeViewModel.init` calls `load()` which starts collecting `MatchRepository.observeMatches()`, and separately starts `observeLatestEvents()`. `SwitchingMatchRepository` picks demo or real data per `AppSettings.demoMode` (default from `BuildConfig.DEMO_MODE_DEFAULT`).

### 5.2 Navigation

Single Activity, Compose Navigation (`AppNavHost.kt`). Deep links: `scorekeeper://match/{matchId}?tab={tab}` and `scorekeeper://join/{code}`. `MainActivity` is `singleTop` and forwards `onNewIntent` to `navController.handleDeepLink`. The same scheme is used by notification taps (`PushService`), the widget, and share text.

### 5.3 Polling and tickers

| Loop | Interval | Where | Scope |
|---|---|---|---|
| Viewer list (`viewer_matches`) | 5 s | `pollingQuery(VIEWER_POLL_MS)`, `MatchRepositoryImpl` ~L72 | `HomeViewModel.viewModelScope` |
| Latest events (`viewer_latest_events`) | 5 s (retry after 15 s on error) | ~L76; `HomeViewModel` ~L65 | `viewModelScope` |
| Match detail (`viewer_match_detail`) | 5 s | ~L80 | `MatchDetailViewModel.viewModelScope` |
| Referee live screens | Realtime WebSocket (300 ms debounce) plus a 20 s safety poll | `liveQuery`, ~L136 | `ManageViewModel`, `DashboardViewModel` |
| Match minute clock | 1 s, local | `rememberNow` | Composition |
| Kick-off countdown | 30 s, local | `HomeScreen.kt` ~L373 | Composition |
| Demo data | 10 s steps | `DemoMatchRepository` | `viewModelScope` |
| Sync engine backoff | 2, 5, 15, 30, 60 s, or immediately on network return | `SyncEngine` | App-lifetime scope (`OfflineSync`) |
| Widget | 15 min periodic WorkManager, on each push message, on refresh tap, and system `updatePeriodMillis` (30 min) | `ScoreWidget.kt` | WorkManager and receiver |

### 5.4 Foreground versus background

- The viewer polling loops are in `viewModelScope`, not lifecycle-gated: a grep finds no `repeatOnLifecycle`, `collectAsStateWithLifecycle` (except in `AuthScreen`), or `ProcessLifecycle` use in the data path. `VERIFIED[code]`
- Therefore polling continues while the Activity is stopped, for as long as Android keeps the process alive (`INFERRED`: ViewModels survive a stopped Activity). When Home is under a match page on the back stack, both loops run, about 3 RPCs per 5 s (about 36 requests per minute per user). Android may freeze or kill a cached process; the code does not manage this.
- With the screen off and the app closed, nothing in the app polls. Only three things can wake it: an FCM data message (`PushService`), WorkManager jobs, and the periodic widget worker.
- Queued referee actions are sent by the in-app `SyncEngine` when the app is alive, and by `SyncWorker` (network-constrained, exponential backoff starting at 10 s) when it is not. A `Mutex` (`sendLock`) stops both from sending the same action concurrently. `VERIFIED[code]`

### 5.5 What survives process death

| Survives (on disk) | Lost (memory only) |
|---|---|
| SharedPreferences: `settings`, `push` (FCM token, follows, alerts_off), `offline_sync` (clock offset), `score_widget`, plus the Supabase session (`INFERRED` location) | Every ViewModel state: match lists, details, errors, `JoinState.withdrawToken`, pending-rejection list |
| `files/offline_ops.json` (the offline queue) | The Realtime socket, in-flight HTTP calls, polling loops, Coil memory cache |
| WorkManager's internal database (scheduled `referee-sync`, periodic `score_widget_refresh`) | The `rejections` list of refused queued actions (`SyncEngine._rejections`, in memory) |
| Cache files (PDF, PNG), saved highlights in `Pictures/ScoreKeeper` | Admin-flag cache `adminCache` |
| Compose saved state restores things like the search text via `rememberSaveable` and the navigation back stack | |

A push message wakes a dead app: `PushService` is `@AndroidEntryPoint`, so a new process runs `Application.onCreate` first. FCM delivery to a force-stopped app is `INFERRED` to be blocked by Android until the user opens the app again (platform behaviour, not tested).

### 5.6 Local storage inventory (`VERIFIED[code]` unless noted)

There is no Room database and no SQLite code in the app (`VERIFIED[code]`: grep for Room, SQLite, DataStore returns nothing).

| Store | Name | Keys or contents (names only) | Written by |
|---|---|---|---|
| SharedPreferences | `settings` | `demo_mode`, `dark_theme`, `silent_notifications` | `AppSettings` |
| SharedPreferences | `push` | `token` (FCM token), `follows` (string set; each entry is the kind, a vertical bar, then the id or lower-cased name, for kinds match, team and player), `alerts_off` (string set) | `FollowRepository` |
| SharedPreferences | `offline_sync` | `offset` (server minus phone clock, ms) | `OfflineSync` |
| SharedPreferences | `score_widget` | `has_match`, `match_id`, `title`, `team_a`, `team_b`, `score`, `status`, `live`, `footer` | `ScoreWidgetUpdater` |
| SharedPreferences (via `multiplatform-settings`) | Session | Key `sb-<url>-session` holding the Supabase session JSON (access and refresh tokens) (`INFERRED`: key format from the `auth-kt` 3.0.3 sources, file location is the library default) | `supabase-kt` Auth |
| File | `files/offline_ops.json` (and a temporary `.tmp` during writes) | Queued referee actions | `OfflineQueue` |
| WorkManager database | Internal | Scheduled jobs `referee-sync`, `score_widget_refresh` (`INFERRED`: Room is packaged via WorkManager) | `androidx.work` |
| Cache files | `cache/reports/` | One PDF match report (older reports deleted first) | `MatchReport.create` |
| Cache files | `cache/share/` | Share PNG | `ShareMatch.shareImage` |
| Image cache | Coil default | Player photos (`INFERRED`: default `ImageLoader`) | Coil |
| Shared media | `Pictures/ScoreKeeper` through `MediaStore` (API 29 and up), app external pictures folder (older) | Saved highlights PNG | `HighlightsImage.saveToGallery` |

---

## 6. Backend execution lifecycle

Everything below runs inside Supabase. Facts from SQL files are `VERIFIED[sql]`. Names, grants, triggers and schedules were confirmed `VERIFIED[live]`. Function bodies were not read live, so drift between a migration body and the deployed body is `UNKNOWN` (signatures and privileges matched).

### 6.1 Request handling (REST and RPC)

1. The phone sends `POST /rest/v1/rpc/<function>` or `GET|POST|PATCH|DELETE /rest/v1/<table>` with the `apikey` header (anon key) and an `Authorization: Bearer` token (the user's access token if signed in, else the anon key; `INFERRED` from `supabase-kt` behaviour).
2. Supabase's API layer passes it to PostgREST, which switches the Postgres role to `anon` or `authenticated` from the JWT `role` claim, sets `request.jwt.claims` (so `auth.uid()` works), and runs the call as a single transaction. (The gateway between the internet and PostgREST is `INFERRED` from Supabase's standard architecture; it is not visible in the workspace.)
3. RLS policies apply to direct table access. `SECURITY DEFINER` functions (`viewer_*`, `join_match`, `referee_op`, `follow`, ...) run with the owner's rights and bypass RLS, so each one must authorise itself. Every definer function in the live catalog has `search_path=public` pinned. `VERIFIED[live]`
4. Errors raised with `raise exception` come back as HTTP 4xx with the message, which the app shows (`MatchRepositoryImpl.rpc`, `wrap`).

### 6.2 Triggers (fire inside the same transaction)

| Trigger | Fires on | Effect |
|---|---|---|
| `matches_set_code` | before insert on `matches` | Generates the human match ID `SK-XXXXXX` |
| `matches_expiry` | before insert or update | Sets `expires_at = now() + 3 days` on insert, and again when status becomes `FINISHED` or `CANCELLED` |
| `matches_touch` | before update | Updates `last_update_time` |
| `matches_create_secret` | after insert | Creates the `match_secrets` row with `join_token` and `assistant_token` |
| `matches_snapshot` | after insert or update | Inserts `to_jsonb(new)` into `match_snapshots` (the basis of the viewer delay) |
| `matches_alerts` (`queue_match_alerts`) | after update | Queues goal and status alerts into `push_outbox` with `send_after = now() + 30 s` |
| `matches_new_alert` (`queue_new_match_alert`) | after insert | If any phone follows either team name, queues a "New match" alert |
| `cards_alerts` (`queue_red_card_alert`) | after insert on `card_events` | Queues a red-card alert |
| `players_follow_alert` (`queue_player_match_alert`) | after insert on `players` | If a phone follows that player name, queues a player-only alert |
| `players_lock_side_trg` | before update on `players` | Blocks changing team after kick-off |
| `on_auth_user_created` | after insert on `auth.users` | `handle_new_user` creates the `profiles` row |

### 6.3 The 30 second viewer delay (`20261103200000_viewer_delay.sql`, `VERIFIED[sql]`, objects `VERIFIED[live]`)

- Every insert or update of a match writes a timestamped snapshot into `match_snapshots`. The table has RLS on and no policies, so only definer functions can read it.
- Viewers never read live tables. The public-read policies were dropped. `viewer_matches(p_limit)`, `viewer_match_detail(p_match)` and `viewer_latest_events()` return data as of `clock_timestamp() - viewer_delay_seconds()`, a function that returns the constant 30. The Kotlin constant `VIEWER_DELAY_SECONDS = 30` mirrors it (`MatchRepository.kt` L16).
- Child events are filtered by `created_at <= cutoff`. The `players` list in `viewer_match_detail` is not time-filtered. `viewer_match_detail` also hides expired matches.
- The snapshot stores the full `matches` row, so `referee_id` is visible to anonymous callers (see finding S12).

### 6.4 Retention and purge

`purge_expired_matches()` runs every 15 minutes from `pg_cron`: it deletes `matches` where `expires_at <= now()` (cascading to players, events, secrets, snapshots, outbox rows) and deletes `referee_ops` older than 7 days. It does not delete Storage objects, `feedback`, `devices` or `follows`. `VERIFIED[sql]`

### 6.5 Push pipeline

1. A referee action updates `matches` or inserts a card or player. Triggers insert rows into `push_outbox` (`kind` is `goal`, `card`, `status` or `match`; `send_after` is 30 s later so the alert never beats the delayed viewer feed).
2. `kickoff-reminders` (every minute) runs `queue_kickoff_reminders()`: for `UPCOMING` matches with `kickoff_at` within 15 minutes and no row in `kickoff_reminders`, it queues a reminder with `send_after = now()`.
3. `send-push` (every 30 s) runs `net.http_post` to `/functions/v1/send-push` with an `Authorization: Bearer` header holding the project's anon key (the key is embedded in the migration `20261104130000_push_cron.sql`; its decoded `role` claim is `anon`). The command text lives in `cron.job.command`, which was deliberately not read.
4. The Edge Function builds a service-role Supabase client from built-in environment variables, calls `claim_push(20)` (a definer function, executable only by `service_role`; the claim uses `FOR UPDATE SKIP LOCKED` and a 2-minute re-claim window), gets a list of alerts with target FCM tokens (joined from `follows` and `devices`, filtered by each device's `alert_prefs`), mints a Google OAuth access token by signing a JWT with the private key in the function secret `FCM_SERVICE_ACCOUNT`, and POSTs one data-only HIGH-priority message per token to `https://fcm.googleapis.com/v1/projects/<project_id>/messages:send`.
5. It then calls `finish_push(ids, dead_tokens)`: marks `sent_at`, deletes devices whose tokens FCM reports as `UNREGISTERED`, `NOT_FOUND` or `INVALID_ARGUMENT`, and deletes outbox rows sent more than a day ago. Alerts are never retried (a failed alert is marked done). `VERIFIED[sql]` for `claim_push` and `finish_push` bodies; the Edge Function source is `VERIFIED[code]` in the repo, but whether that exact version is deployed is `UNKNOWN`.

### 6.6 Auth, Storage and Realtime

- GoTrue handles sign-up, password sign-in, email resend and token refresh. Whether email confirmation and open sign-up are enabled is a dashboard setting (`UNKNOWN`); the app assumes confirmation is on (`AuthRepositoryImpl` comments, `EmailNotVerifiedException`).
- Storage accepts photo uploads under the `INSERT` policy and serves public objects by URL.
- Realtime streams `postgres_changes` to referee clients, filtered by RLS for the subscriber's JWT.

---

## 7. Database execution and connectivity

- The app has no JDBC, no Room entities, and no connection string. It reaches Postgres only through managed HTTP layers: PostgREST (`/rest/v1`), GoTrue (`/auth/v1`), Storage (`/storage/v1`) and Realtime (`/realtime/v1` WebSocket). `VERIFIED[code]`
- Credentials in the app: `SUPABASE_URL` and `SUPABASE_ANON_KEY` from the root `.env`, compiled into `BuildConfig`. The `.env` key's decoded `role` claim is `anon` (not `service_role`). `VERIFIED[code]`
- A pooler host exists for the CLI (`supabase/.temp/pooler-url`); only the developer's CLI uses it.

| Postgres role | Who uses it | How it gets there |
|---|---|---|
| `anon` | Every viewer, and any signed-out referee screen, plus Supabase Storage uploads from signed-out users | `apikey` and Bearer both equal the anon key |
| `authenticated` | Signed-in referees and assistants | Bearer is the GoTrue access token (JWT with `role=authenticated`, `sub=user id`) |
| `service_role` | Only the Edge Function `send-push` (`claim_push`, `finish_push`). The key is a built-in function environment value, not in the repo or the APK. | Edge Runtime |
| `postgres` (owner) | `pg_cron` jobs and definer functions | Inside the database (`INFERRED`: cron job owner and function owners were not queried) |

How authorization is layered (`VERIFIED[live]` for policies and grants):

1. Viewers (`anon`): no table policy grants them any rows. All reads go through `viewer_*` definer functions, which expose only the delayed snapshot data. Writes go through anonymous RPCs that guard themselves: `join_match`, `withdraw_player`, `follow`, `unfollow`, `set_alert_prefs`, `register_device`, `my_follows`, `submit_feedback`.
2. Referees (`authenticated`): table policies `... referee write` (FOR ALL) require `matches.referee_id = auth.uid()`. In-match actions go through `referee_op`, a definer function that checks owner, admin or assistant, and restricts assistants to `goal`, `card`, `sub`, `save`, `penalty`, `delete_event`.
3. Admins: policies `... admin all` use `is_admin()`, which reads `profiles.is_admin`.
4. All 18 public tables have RLS enabled. `anon` and `authenticated` hold the default broad Supabase table grants (`SELECT`, `INSERT`, `UPDATE`, `DELETE`, `TRUNCATE`, ...), so RLS is the only barrier on every table. `VERIFIED[live]`

Policy roles are `{public}` (all roles) and rely on `auth.uid()` returning NULL for anonymous callers. `VERIFIED[live]`

Grants on functions: every function in `public` has default `PUBLIC` execute unless revoked. Live catalog shows `claim_push`, `finish_push`, `queue_kickoff_reminders` and `gen_assistant_token` are not executable by `anon` or `authenticated`. Referee-only definer functions (`referee_op`, assistant functions, `match_officials`) are `authenticated` only. Many invoker helpers (`add_goal`, `host_match`, `set_match_status`, ...) are executable by `anon` too but fail inside (`auth.uid()` check or RLS). `VERIFIED[live]`

---

## 8. End-to-end API data flow

Common to all journeys: base URL is `https://<project-ref>.supabase.co`; every REST call carries the `apikey` header. All HTTP is made by `supabase-kt` through OkHttp.

### 8.0 Inventory of every network call the app makes (`VERIFIED[code]` unless noted)

All paths are relative to `https://<project-ref>.supabase.co`. "Role" is the Postgres role that executes the call; grants were checked live (`VERIFIED[live]`).

**REST RPC (`POST /rest/v1/rpc/<name>`)**

| RPC | Android file and function | Role | Purpose |
|---|---|---|---|
| `viewer_matches` | `MatchRepositoryImpl.observeMatches`; also the widget through `ScoreWidgetUpdater.refresh` | anon or authenticated | Delayed match list |
| `viewer_latest_events` | `MatchRepositoryImpl.observeLatestEvents` | anon or authenticated | Latest goal or card per live match |
| `viewer_match_detail` | `MatchRepositoryImpl.observeMatchDetail` | anon or authenticated | Delayed match detail |
| `get_join_info` | `MatchRepositoryImpl.joinInfo` | anon or authenticated | Look up a match by join code |
| `join_match` | `MatchRepositoryImpl.joinMatch` | anon or authenticated | Add a player, returns withdraw token |
| `withdraw_player` | `MatchRepositoryImpl.withdrawFromMatch` | anon or authenticated | Remove self before kick-off |
| `host_match` | `MatchRepositoryImpl.hostMatch` | authenticated (executable by anon but rejects) | Create a match |
| `referee_op` | `RefereeOpApi.send` (`OfflineSync.kt`), called by `MatchRepositoryImpl.op` and `OfflineSync.sendQueued` | authenticated | Every in-match action |
| `server_time` | `RefereeOpApi.serverTimeMillis` | anon or authenticated | Clock offset for tap times |
| `join_as_assistant`, `assistant_code`, `new_assistant_code`, `list_assistants`, `remove_assistant`, `leave_assistant` | `MatchRepositoryImpl` (assistant section) | authenticated | Assistant referee management |
| `match_officials` | `MatchRepositoryImpl.officials` | authenticated | Names for the PDF report |
| `follow`, `unfollow` | `FollowRepository.call` | anon or authenticated | Follow or unfollow a match, team or player |
| `set_alert_prefs` | `FollowRepository.sendAlertPrefs` | anon or authenticated | Alert kinds switched off |
| `submit_feedback` | `FeedbackRepository.submit` | anon or authenticated | Feedback |

Defined in the database but never called by the Android app: `register_device` (called inside `follow`), `my_follows`, and the individual rule functions (`set_match_status`, `add_goal`, ...) which only `referee_op` calls. `claim_push` and `finish_push` are called only by the Edge Function.

**REST tables (PostgREST)**

| Request | Android file and function | Notes |
|---|---|---|
| `GET /rest/v1/matches` (`?id=eq.`) | `MatchRepositoryImpl.fetchDetail`; `observeMyMatches` (ordered by `created_at`) | RLS: own, assisted, or admin rows |
| `GET` on `goal_events`, `card_events`, `substitution_events`, `penalty_events`, `players`, `save_events` filtered by `match_id` | `MatchRepositoryImpl.fetchDetail` (seven parallel calls) | Referee screens only |
| `GET /rest/v1/match_secrets` | `MatchRepositoryImpl.joinCode` | Owner or admin only |
| `GET /rest/v1/profiles` | `MatchRepositoryImpl.isAdmin` | Own row |
| `PATCH /rest/v1/matches` | `setKickoff`, `updateMatch` | Direct write, not queued |
| `DELETE /rest/v1/matches` | `deleteMatch` | Direct write |
| `POST /rest/v1/players` | `addPlayer` | Direct write |
| `PATCH` and `DELETE /rest/v1/players` | `movePlayer`, `removePlayer` | Direct write |

**Auth (GoTrue), through `AuthRepositoryImpl`** (path names `INFERRED` from the SDK calls): `signUpWith(Email)` to `/auth/v1/signup`; `signInWith(Email)` to `/auth/v1/token?grant_type=password`; `resendEmail` to `/auth/v1/resend`; `retrieveUserForCurrentSession` to `/auth/v1/user`; `signOut` to `/auth/v1/logout`; automatic refresh to `/auth/v1/token?grant_type=refresh_token` (done by the SDK).

**Realtime:** one WebSocket to `/realtime/v1`; a channel named `rt-<random uuid>` with `postgres_changes` on `public` tables (`MatchRepositoryImpl.liveQuery`). Tables: `matches` for the dashboard; `matches`, `goal_events`, `card_events`, `substitution_events`, `penalty_events`, `players`, `save_events` for a managed match. Used only by referee screens.

**Storage:** `POST /storage/v1/object/player-photos/players/<uuid>.jpg` (`MatchRepositoryImpl.uploadPhoto`); public reads `GET /storage/v1/object/public/player-photos/...` through Coil `AsyncImage` (`Forms.kt` `PlayerAvatar`) and `Coil.imageLoader` in `HighlightsImage.loadPhotos`.

**Firebase:** `FirebaseMessaging.getInstance().token` in `FollowRepository.token()` (Google endpoints through Play services); `PushService.onNewToken` receives rotations; messages arrive in `PushService.onMessageReceived`.

**Server-initiated:** `pg_cron` to `net.http_post` to `/functions/v1/send-push`; Edge Function to `oauth2.googleapis.com/token` and `fcm.googleapis.com/v1/projects/<id>/messages:send`.

### 8.1 Journey A: app launch and match list

| Aspect | Detail |
|---|---|
| User does | Taps the app icon |
| Android components | `ScoreKeeperApp`, `MainActivity`, `AppNavHost`, `HomeScreen`, `HomeViewModel`, `SwitchingMatchRepository`, `MatchRepositoryImpl.observeMatches` / `observeLatestEvents` |
| Local functions | Hilt wiring, load of prefs and queue, `HomeScreen` search filter `matchesQuery`, sectioning into live, upcoming and finished, minute label from `Match.minuteLabel`, kick-off label |
| HTTP request | Yes, repeated every 5 s: `POST /rest/v1/rpc/viewer_matches` body `{"p_limit":200}`, and `POST /rest/v1/rpc/viewer_latest_events`. In Demo mode no request is made. |
| Backend processing | PostgREST runs the definer SQL as `anon`. It joins `matches` to the newest `match_snapshots` row at or before now minus 30 s, excludes expired matches, merges `expires_at`. |
| DB access | Read only: `matches`, `match_snapshots`, `goal_events`, `card_events` |
| Response | JSON array of match objects decoded by `decodeList<Match>` |
| Receiver and UI update | `pollingQuery` flow into `HomeViewModel._state` into `HomeScreen` recomposition; `distinctUntilChanged` suppresses identical lists |
| Stored locally | Nothing about matches. Only prefs read (`settings`). |
| Failure mode | If the very first fetch fails, the flow ends (`flow { emit(fetch()); while ... }` throws before the loop). `HomeViewModel.load()` shows the error and no polling continues until pull-to-refresh or retry. Later failures are retried silently. `VERIFIED[code]` (`MatchRepositoryImpl` ~L108-L113, `HomeViewModel` ~L78) |

```mermaid
sequenceDiagram
    autonumber
    actor U as User
    participant App as MainActivity and HomeViewModel
    participant Repo as MatchRepositoryImpl
    participant API as PostgREST (Supabase)
    participant DB as Postgres
    U->>App: Open app
    App->>App: Hilt init, read prefs, load offline queue file
    App->>Repo: observeMatches() every 5 s
    Repo->>API: POST /rest/v1/rpc/viewer_matches (anon key)
    API->>DB: select as role anon, SECURITY DEFINER viewer_matches
    DB-->>API: delayed snapshot rows as jsonb
    API-->>Repo: 200 JSON list
    Repo-->>App: Flow emits List of Match
    App-->>U: Live, upcoming and finished sections
    loop every 5 s while process is alive
        Repo->>API: POST viewer_matches and viewer_latest_events
        API-->>Repo: updated lists
    end
```

### 8.2 Journey B: opening a match page

| Aspect | Detail |
|---|---|
| User does | Taps a match card, or opens `scorekeeper://match/<id>` from a notification, widget or share link |
| Android components | `AppNavHost` (deep link), `MatchDetailScreen`, `MatchDetailViewModel` (`SavedStateHandle` provides the id), `observeMatchDetail`, Coil `AsyncImage` in `PlayerAvatar`, `ShareButton` (`ShareMatch.kt`) |
| Local functions | Merge of goals, cards and substitutions by `inMatchOrder`, penalties sorted, stats tab and commentary text built locally, share text, highlights PNG rendering (`HighlightsImage.kt`), PDF not involved |
| HTTP request | Yes, every 5 s: `POST /rest/v1/rpc/viewer_match_detail` with `{"p_match":"<uuid>"}`. Photos: `GET /storage/v1/object/public/player-photos/players/<uuid>.jpg` via Coil. |
| Backend processing | Definer function returns `{match, goals, cards, subs, saves, penalties, players}` as of 30 s ago, or `null` if the match is unknown, not yet visible or expired |
| DB access | Read only: `matches`, `match_snapshots`, five event tables, `players` |
| Response | One JSON object. A `null` result is turned into the message "This match isn't available yet..." |
| UI update | `MatchDetailUiState` updated, tabs recompose; the 1 s `rememberNow` ticker (offset by 30 s) animates the minute |
| Stored locally | Coil image cache (library default). Sharing writes `cacheDir/share/ScoreKeeper_<code>.png` via `FileProvider`; "save highlights" writes to `Pictures/ScoreKeeper` through `MediaStore` |

```mermaid
sequenceDiagram
    autonumber
    actor U as User
    participant UI as MatchDetailScreen
    participant VM as MatchDetailViewModel
    participant Repo as MatchRepositoryImpl
    participant API as PostgREST
    participant ST as Supabase Storage
    U->>UI: Tap match or deep link
    UI->>VM: create with matchId
    VM->>Repo: observeMatchDetail(matchId)
    Repo->>API: POST rpc/viewer_match_detail p_match
    API-->>Repo: jsonb match, goals, cards, subs, players
    Repo-->>VM: MatchDetail
    VM-->>UI: state update
    UI->>ST: GET public player photo (Coil)
    ST-->>UI: image bytes
    loop every 5 s
        Repo->>API: POST rpc/viewer_match_detail
        API-->>Repo: new snapshot if changed
    end
    U->>UI: Share highlights
    UI->>UI: render PNG locally, FileProvider, share sheet
```

### 8.3 Journey C: following a team, player or match

| Aspect | Detail |
|---|---|
| User does | Taps the bell or a follow button on the match page or lineup |
| Android components | `FollowController` (asks `POST_NOTIFICATIONS` on API 33 and up), `MatchDetailViewModel.toggleFollow`, `FollowRepository.toggle`, Firebase Messaging SDK, Play services |
| Local functions | `key(kind, target)` builds an entry of kind, a vertical bar, then the lower-cased target; demo detection by non-UUID id; follows set saved to prefs |
| HTTP request | (1) If no cached token, the Firebase SDK asks Google for a token (Google endpoints, not Supabase). (2) `POST /rest/v1/rpc/follow` with `{"p_token","p_kind","p_target"}` (or `unfollow`). Demo matches and anything followed from a demo match make no request (`localOnly`). |
| Backend processing | `follow` (definer, anon allowed) calls `register_device(p_token)`: requires length at least 20, upserts `devices`, then inserts into `follows` with `on conflict do nothing`. Kind must be `match`, `team` or `player`. |
| DB access | Write: `devices`, `follows` |
| Response | Void (success or an error message) |
| UI update | On success `FollowRepository._follows` is updated, the bell turns on, a pop-up shows what alerts to expect |
| Stored locally | SharedPreferences `push`: `token`, `follows` (set of strings), `alerts_off` |
| Notes | The token is not registered at app start; it is only sent when the user first follows something or changes an alert switch. `PushService.onNewToken` re-sends follows and alert preferences with the new token. `my_follows` exists in the database but the app never calls it. `VERIFIED[code]` |

```mermaid
sequenceDiagram
    autonumber
    actor U as User
    participant FC as FollowController
    participant FR as FollowRepository
    participant FCM as Firebase SDK and Google
    participant API as PostgREST
    participant DB as Postgres
    U->>FC: Tap follow team
    FC->>FC: ask POST_NOTIFICATIONS if needed
    FC->>FR: toggle(team, name)
    FR->>FR: read token from prefs
    alt no cached token
        FR->>FCM: getToken()
        FCM-->>FR: FCM registration token
        FR->>FR: save token in prefs push
    end
    FR->>API: POST rpc/follow p_token p_kind p_target
    API->>DB: follow() then register_device() upsert devices, insert follows
    DB-->>API: ok
    API-->>FR: 204 or 200
    FR->>FR: save follows set in prefs
    FR-->>FC: now following
    FC-->>U: bell on and what-you-will-get dialog
```

### 8.4 Journey D: referee login and hosting a match

| Aspect | Detail |
|---|---|
| User does | Opens the menu, chooses Host, signs in (or signs up, then verifies by email), taps "Host a match" and fills the setup form |
| Android components | `AuthScreen`, `AuthViewModel`, `AuthRepositoryImpl`, `RefereeDashboardScreen`, `DashboardViewModel`, `MatchSetupScreen`, `SetupViewModel`, `MatchRepositoryImpl.hostMatch`, `RosterScreen` |
| Local functions | Form validation, friendly error mapping (`friendly()`), formation helpers, kick-off time picker |
| HTTP requests | Sign-in: `POST /auth/v1/token?grant_type=password`. Verification check: `GET /auth/v1/user`. Sign-up: `POST /auth/v1/signup`; resend: `POST /auth/v1/resend`. Admin flag: `GET /rest/v1/profiles?id=eq.<uid>`. Dashboard: `GET /rest/v1/matches?order=created_at.desc` plus a Realtime WebSocket on the `matches` table. Host: `POST /rest/v1/rpc/host_match`. Join code: `GET /rest/v1/match_secrets?match_id=eq.<id>`. (Path details for auth endpoints are `INFERRED` from GoTrue conventions and the SDK calls used.) |
| Backend processing | GoTrue checks the password against `auth.users`, returns access and refresh tokens. `host_match` (invoker) requires `auth.uid()`, validates formations (5 to 11 players), inserts a `matches` row. Triggers then set `match_code`, `expires_at`, create `match_secrets`, write the first snapshot, and may queue a "New match" alert. |
| DB access | Read: `auth.users` (GoTrue), `profiles`, `matches`, `match_secrets`. Write: `matches`, `match_secrets`, `match_snapshots`, maybe `push_outbox`. |
| Response | Tokens (login). A uuid (host). |
| UI update | `AuthState.Success` navigates to the dashboard; `onDone(matchId)` opens the roster; the join and assistant codes are shown and shareable |
| Stored locally | Supabase session in SharedPreferences (`INFERRED` location; JSON with access and refresh tokens, plain text) |

```mermaid
sequenceDiagram
    autonumber
    actor R as Referee
    participant AS as AuthScreen and AuthViewModel
    participant AR as AuthRepositoryImpl
    participant GT as Supabase Auth (GoTrue)
    participant SS as SetupViewModel and MatchRepositoryImpl
    participant API as PostgREST
    participant DB as Postgres
    R->>AS: Enter email and password
    AS->>AR: loginReferee()
    AR->>GT: password sign-in
    GT-->>AR: access and refresh tokens
    AR->>AR: SDK saves session in SharedPreferences
    AR->>GT: GET user (email confirmed?)
    GT-->>AS: Success
    R->>SS: Submit match setup
    SS->>API: POST rpc/host_match (Bearer access token)
    API->>DB: insert matches as role authenticated
    DB->>DB: triggers set code, expiry, secrets, snapshot
    DB-->>API: new match uuid
    API-->>SS: uuid
    SS-->>R: open roster and show join code
```

### 8.5 Journey E: a referee action while offline, then sync

| Aspect | Detail |
|---|---|
| User does | Taps "Goal" on `MatchControlScreen` with no signal |
| Android components | `MatchControlScreen`, `ManageViewModel.run`, `MatchRepositoryImpl.addGoal` then private `op()`, `OfflineSync`, `OfflineQueue`, `SyncEngine`, `SyncScheduler` and `SyncWorker`, `OptimisticMatch`, `PendingUi` |
| Local functions | `op()` creates a random op id (UUID), reads the tap time from `OfflineSync.serverNowMillis()` (phone clock plus a cached server offset), tries immediate send with an 8 s timeout, classifies failure with `isTransientFailure`, appends to the queue file atomically (temp file then rename), starts the ordered sender, schedules a network-constrained WorkManager job. `OptimisticMatch` simulates the score, phase and clock on screen for `set_status`, `start_extra_time` and `goal` only. |
| HTTP request | First attempt fails (no network). Later `POST /rest/v1/rpc/referee_op` with `p_op`, `p_match`, `p_kind`, `p_args`, `p_at`. Also `POST /rest/v1/rpc/server_time` to measure clock offset. |
| Backend processing | `referee_op` (definer, `authenticated` only) checks login and owner, admin or assistant, inserts the op id into `referee_ops` (`on conflict do nothing` means a duplicate returns `'duplicate'`), clamps `p_at` to between now minus 12 h and now, sets the transaction-local `app.now_override`, then dispatches to `add_goal`. `add_goal` inserts a `goal_events` row with `match_time_seconds = match_elapsed(m)` computed from the replayed time, and increments the score. Rule violations raise an exception. |
| DB access | Read: `matches`, `profiles` (for `is_admin()`), `match_assistants`, event tables (for validation). Write: `referee_ops`, `goal_events`, `matches`, `match_snapshots`, `push_outbox` (goal alert). |
| Response | `"ok"` or `"duplicate"`; a rule violation returns an error. |
| UI update | Success: op removed from queue, `ManageViewModel` refetches via `repo.matchDetail`. Realtime and a 20 s poll also refresh. Transient failure: stays in queue, banner "No signal: saved on this phone". Rejected: removed and shown in `SyncBanner`. |
| Stored locally | `files/offline_ops.json` (JSON list of `QueuedOp`: id, userId, matchId, kind, args, atMillis, plain text), prefs `offline_sync` key `offset`, WorkManager DB entry |

```mermaid
sequenceDiagram
    autonumber
    actor R as Referee
    participant UI as MatchControlScreen
    participant VM as ManageViewModel
    participant Repo as MatchRepositoryImpl op()
    participant Q as OfflineQueue file
    participant SE as SyncEngine and SyncWorker
    participant API as PostgREST
    participant DB as Postgres referee_op
    R->>UI: Tap Goal while offline
    UI->>VM: run addGoal
    VM->>Repo: addGoal
    Repo->>API: referee_op immediate try 8 s timeout
    API--x Repo: network failure (transient)
    Repo->>Q: append QueuedOp with id and tap time
    Repo->>SE: kick and schedule WorkManager (needs network)
    VM-->>UI: show pending row and simulated score
    Note over SE: network returns, callback or WorkManager fires
    SE->>API: POST rpc/referee_op p_op p_kind p_args p_at
    API->>DB: referee_op as authenticated
    DB->>DB: auth, owner check, idempotency insert, clamp p_at, add_goal, triggers
    DB-->>API: ok
    API-->>SE: ok
    SE->>Q: remove op
    VM->>API: refetch match detail
    VM-->>UI: queue empty, real score
```

### 8.6 Journey F: player photo upload and join

| Aspect | Detail |
|---|---|
| User does | A player opens `scorekeeper://join/<code>` or types the 6 character code, picks a photo, name, number and position, and taps Join. A referee can also upload a photo from the roster screen. |
| Android components | `JoinMatchScreen`, `JoinViewModel`, `rememberPhotoPicker` (system Photo Picker, no storage permission), `compressImage` in `Forms.kt`, `MatchRepositoryImpl.joinInfo`, `uploadPhoto`, `joinMatch`, `withdrawFromMatch` |
| Local functions | Image decode, downscale to at most 800 px, JPEG quality 85 (`Forms.kt`); form validation (name not blank, number 1 to 99, position chosen) |
| HTTP requests | (1) `POST /rest/v1/rpc/get_join_info` with `p_token`. (2) `POST /storage/v1/object/player-photos/players/<uuid>.jpg` (content type JPEG). (3) `POST /rest/v1/rpc/join_match`. Withdraw: `POST /rest/v1/rpc/withdraw_player`. |
| Backend processing | `get_join_info` and `join_match` are definer functions run as `anon`: look up `match_secrets.join_token`, require status `UPCOMING`, validate number and position, enforce squad size, insert `players` (unique jersey per team index), insert `player_secrets` with a random withdraw token, return the token. Storage checks the `INSERT` policy and bucket limits (2 MB, MIME). |
| DB access | Read: `match_secrets`, `matches`, `players`. Write: `players`, `player_secrets`, `storage.objects`, possibly `push_outbox` through `players_follow_alert`. |
| Response | Join: the withdraw token as a string. Storage: object path; the app builds the public URL locally (`bucket.publicUrl(path)`). |
| UI update | "Joined successfully" screen with a Withdraw button |
| Stored locally | Nothing durable. The withdraw token lives only in `JoinViewModel` state, so after process death the player cannot withdraw by themselves (the referee still can). |
| Server gaps | `join_match` does not validate `p_photo_url` or the length of `p_name` (`VERIFIED[sql]` `20261103090000_withdraw_moves_unlimited_subs.sql`). Anything can be supplied by calling the RPC directly. |

```mermaid
sequenceDiagram
    autonumber
    actor P as Player
    participant UI as JoinMatchScreen
    participant VM as JoinViewModel
    participant Repo as MatchRepositoryImpl
    participant API as PostgREST
    participant ST as Supabase Storage
    participant DB as Postgres
    P->>UI: Enter code
    UI->>VM: lookup()
    VM->>Repo: joinInfo(code)
    Repo->>API: POST rpc/get_join_info
    API->>DB: definer lookup in match_secrets
    DB-->>Repo: match and team names
    P->>UI: pick photo, name, number, position
    UI->>UI: compress to 800 px JPEG on device
    VM->>Repo: uploadPhoto(bytes)
    Repo->>ST: POST object player-photos/players/uuid.jpg
    ST->>DB: check storage.objects insert policy
    ST-->>Repo: stored
    Repo->>Repo: build public URL
    VM->>Repo: joinMatch(code, side, name, number, position, photoUrl)
    Repo->>API: POST rpc/join_match
    API->>DB: validate, insert players and player_secrets
    DB-->>Repo: withdraw token
    Repo-->>UI: Joined, token kept in memory only
```

### 8.7 Journey G: submitting feedback

| Aspect | Detail |
|---|---|
| User does | About us, Give us feedback, enters email, rating 1 to 10, message, Send |
| Android components | `FeedbackScreen`, `FeedbackViewModel`, `FeedbackRepository.submit` |
| Local functions | `Patterns.EMAIL_ADDRESS` check, rating 1 to 10, message not blank; reads `versionName` from `PackageManager` |
| HTTP request | `POST /rest/v1/rpc/submit_feedback` with `p_email`, `p_rating`, `p_message`, `p_app_version` |
| Backend processing | Definer function: lower-cases and validates email with a regex, rating 1 to 10, message 1 to 2000 characters, at most 5 per email per hour, inserts. Table has RLS enabled and no policies (not readable through the API). |
| DB access | Read (count for the rate check) and write `feedback` |
| Response | Void or an error message |
| UI update | "Sent" confirmation; a rating of 9 or 10 offers a store-rating prompt |
| Stored locally | None |

```mermaid
sequenceDiagram
    autonumber
    actor U as User
    participant UI as FeedbackScreen
    participant VM as FeedbackViewModel
    participant FR as FeedbackRepository
    participant API as PostgREST
    participant DB as Postgres
    U->>UI: Fill email, rating, message
    UI->>VM: send()
    VM->>VM: validate email, rating, text
    VM->>FR: submit()
    FR->>API: POST rpc/submit_feedback (anon key)
    API->>DB: definer function validates and rate-checks by email
    DB->>DB: insert into feedback
    DB-->>API: ok
    API-->>FR: 200
    FR-->>UI: sent
    UI-->>U: Thank you screen
```

### 8.8 Journey H: a push alert from database trigger to the phone

| Aspect | Detail |
|---|---|
| User does | Nothing (a referee taps a goal, or a kick-off reminder is due) |
| Android components | `PushService.onMessageReceived`, `AppSettings.silentNotifications`, `ScoreWidgetUpdater.refreshInBackground`, `MainActivity` deep link |
| Local functions | Builds the notification from the data fields `title`, `body`, `matchId` (the server sends data-only messages); chooses channel `match_alerts` or `match_alerts_silent`; skips if API 33 and permission denied; creates a `PendingIntent` for `scorekeeper://match/<id>` |
| HTTP request from the phone | None for receiving. The push arrives over Google's connection. Server side: `net.http_post` to the Edge Function, then Google OAuth and FCM calls. |
| Backend processing | Triggers insert `push_outbox` rows with `send_after`; `send-push` claims due rows, resolves tokens through `follows` and `devices.alert_prefs`, calls FCM, then `finish_push` |
| DB access | Write: `push_outbox`. Read: `follows`, `devices`, `matches`, `players`. Delete: dead `devices` tokens and old `push_outbox` rows. |
| UI update | System notification; tapping opens the match; the widget refreshes in the background |
| Stored locally | Nothing new |
| Latency | Alert time is 30 s after the database event plus up to 30 s waiting for the next cron tick (`INFERRED` from the schedules), so roughly 30 to 60 s plus FCM delivery |

```mermaid
sequenceDiagram
    autonumber
    participant Ref as Referee app
    participant DB as Postgres
    participant Cron as pg_cron (every 30 s)
    participant EF as Edge Function send-push
    participant G as Google OAuth and FCM
    participant Ph as Phone PushService
    Ref->>DB: referee_op goal
    DB->>DB: matches_alerts trigger inserts push_outbox send_after now plus 30 s
    Cron->>EF: net.http_post with anon key
    EF->>DB: rpc claim_push(20) as service_role
    DB-->>EF: alerts with target tokens filtered by follows and alert_prefs
    EF->>G: sign JWT with FCM_SERVICE_ACCOUNT, get access token
    EF->>G: POST messages:send data-only HIGH per token
    G-->>Ph: data message via Play services
    Ph->>Ph: build notification, refresh widget
    EF->>DB: rpc finish_push(ids, dead tokens)
    Ph-->>Ph: tap opens scorekeeper://match/id
```

### 8.9 Journey I: the home-screen widget refresh

| Aspect | Detail |
|---|---|
| User does | Adds the widget from Settings (`requestPinAppWidget`) or the launcher, and taps the refresh arrow or the widget |
| Android components | `ScoreWidgetProvider` (`onEnabled`, `onUpdate`, `onReceive` for `ACTION_REFRESH`), `ScoreWidgetWorker` (periodic 15 min, needs network), `ScoreWidgetUpdater`, `WidgetEntryPoint` (Hilt entry point), `PushService` |
| Local functions | `pick()` chooses the most important followed match (in progress, then upcoming, then finished; or any live match if nothing followed); status label offset by 30 s; `render()` builds `RemoteViews` from prefs |
| HTTP request | Yes: the same `POST rpc/viewer_matches` through `MatchRepository.observeMatches().first()` with a 15 s timeout. If Demo mode is on, it renders demo data and makes no request. |
| Backend processing | Same as Journey A |
| UI update | `AppWidgetManager.updateAppWidget`; the launcher process draws it. On failure it keeps the old values and sets the footer "Couldn't refresh". |
| Stored locally | SharedPreferences `score_widget`: `has_match`, `match_id`, `title`, `team_a`, `team_b`, `score`, `status`, `live`, `footer` |

```mermaid
sequenceDiagram
    autonumber
    actor U as User
    participant L as Launcher widget
    participant WP as ScoreWidgetProvider and Worker
    participant WU as ScoreWidgetUpdater
    participant Repo as MatchRepository
    participant API as PostgREST
    U->>L: Tap refresh, or 15 min timer, or push arrives
    L->>WP: ACTION_REFRESH broadcast or WorkManager run
    WP->>WU: refresh()
    WU->>Repo: observeMatches().first() within 15 s
    Repo->>API: POST rpc/viewer_matches
    API-->>Repo: delayed match list
    WU->>WU: pick followed match, write prefs score_widget
    WU->>L: RemoteViews updateAppWidget
    L-->>U: score and status
```

---

## 9. Local versus remote processing

| Activity | Where | Evidence |
|---|---|---|
| Rendering screens, animations, theming | Local | Compose in `ui/`, `AppSettings` |
| Live minute and countdown | Local (computed from `clock_started_at`, `current_time_seconds`, and the phone clock minus 30 s for viewers) | `Match.elapsedSeconds`, `rememberNow` |
| Search by team or match ID | Local filter over the list already downloaded | `HomeScreen.kt` ~L140 |
| Merging and ordering events, building stats and commentary text | Local | `inMatchOrder`, `StatsTab.kt`, `CommentaryList.kt` |
| Input validation (UI level) | Local: email pattern, number ranges, required fields | `FeedbackScreen`, `JoinMatchScreen` |
| Authoritative validation and football rules | Remote: `referee_op` and the SQL functions raise errors on invalid phase changes, goals outside live play, and so on | SQL migrations; the app only mirrors a subset in `OptimisticMatch` |
| Authentication | Remote (GoTrue). Local: holding and presenting the session | `AuthRepositoryImpl` |
| Authorization | Remote only: RLS, `is_admin()`, `referee_op` role checks, join and assistant codes. Local checks (`isOwner`, `isAdmin` cache) only hide buttons. | SQL, `MatchDetailViewModel.isOwner` |
| DB reads and writes | Remote only | `MatchRepositoryImpl` |
| Business-critical processing (scores, clock, status, delay, retention, alert queuing) | Remote, inside Postgres | triggers and functions |
| Uploads | Image compressed locally, stored remotely | `Forms.kt`, `uploadPhoto` |
| Downloads | Public photos via Coil (cached locally) | `PlayerAvatar` |
| Background sync | Local scheduling and ordering; remote application and idempotency | `SyncEngine`, `referee_ops` |
| Local DB operations | None in app code. WorkManager keeps its own internal SQLite. | No Room or SQLite code; `VERIFIED[apk]` Room service present |
| File generation | Local: PDF match report (`PdfDocument`), highlights PNG, share text | `MatchReport.kt`, `HighlightsImage.kt`, `ShareMatch.kt` |
| Push fan-out and delivery | Remote (Postgres, Edge Function, FCM); local display only | `send-push`, `PushService` |
| Retention and purge | Remote cron | `purge_expired_matches` |

### 9.1 What works with no internet

| Feature | Works offline? | Notes |
|---|---|---|
| Open the app, navigate, theme and settings | Yes | Prefs are local |
| Demo mode: browse simulated matches and details | Yes | `DemoMatchRepository`, no network |
| Follow something from a demo match | Yes (local only) | `localOnly` path |
| Real match list and match details, cold start | No | No local match cache; the first fetch throws and an error is shown |
| Real match list, after already loaded, then signal lost | Partly | Last data stays on screen in memory; polling retries silently; lost if the process dies |
| Follow or unfollow a real match, team or player | No | Needs `follow` or `unfollow` RPC and a token |
| Change alert switches | No | The switch moves only after the server accepts (`setAlert`) |
| Silent notifications, dark theme, Demo toggle | Yes | Local prefs |
| Receive push alerts | No (needs a connection to Google) | Delivered when the phone reconnects only if FCM still holds the message (`INFERRED`, platform TTL not configured here) |
| Home-screen widget | Shows the last stored score with a "Couldn't refresh" footer | `score_widget` prefs |
| Referee sign-in | No | GoTrue |
| Referee resumes an already-open match, then goes offline | Yes for these queued actions: status changes, clock set, added time, extra time, goal, card, sub, save, penalty, delete event, cancel, finish as draw, revert | `OpKind` in `QueuedOp.kt` |
| Referee opens a match screen from cold start offline | No | `observeManagedMatch` does an initial fetch that fails |
| Create, edit or delete a match; set kick-off; roster add, move, remove; assistant codes; match report data; photo upload | No | Direct table or RPC calls, not queued |
| Join a match as a player | No | RPC and upload |
| Share text and generate highlights PNG for a loaded match | Yes (photos missing if not cached) | Local rendering, 8 s photo wait |
| Generate PDF report | Needs the officials call (`match_officials`); falls back to empty list on failure (`runCatching`) | `ManageViewModel.buildReport` |
| Submit feedback | No | No queue for feedback |

---

## 10. Offline functionality

### 10.1 Classification

| Experience | Classification | Reason |
|---|---|---|
| Viewer (real data) | Mostly online | No local database, no persisted cache, polling every 5 s, cold start with no network shows an error |
| Referee | Partial offline | A durable, ordered, idempotent write queue exists for in-match actions, with on-screen simulation. Everything else, including login and loading a match, needs a connection. |
| Demo mode | Fully offline for viewing | Simulated data in memory; referee actions throw "Not available in demo mode" (`DemoMatchRepository.demo()`). Note `SwitchingMatchRepository` routes referee calls to the real repository regardless of Demo mode. |

### 10.2 The offline queue

- Each action becomes a `QueuedOp` (id, userId, matchId, kind, args, `atMillis`) appended to `files/offline_ops.json` with an atomic temp-file rename (`OfflineQueue.write`). `VERIFIED[code]`
- The tap time is measured on the phone clock corrected by the cached offset to the server clock (`OfflineSync.measureOffset`, refreshed at app start and when the network returns). The server replays the action as of that time, clamped to the previous 12 hours. `VERIFIED[code]` `VERIFIED[sql]`
- Order is strict, one at a time. If any action for the signed-in user is already waiting, new actions are appended rather than sent immediately. `VERIFIED[code]` (`op()`: `waiting`)
- Idempotency: the same op id is used for the immediate try and the queued copy; `referee_ops.op_id` is the primary key, so a replay returns `duplicate`. `VERIFIED[sql]`
- Triggers to send: in-app loop with backoff (2, 5, 15, 30, 60 s), network callback, `SyncWorker` with `NetworkType.CONNECTED`. `VERIFIED[code]`

### 10.3 Limits and failure modes

1. Queued actions are bound to the signing-in user id. After a different referee signs in, the first user's actions are not sent and remain in the file (`firstOrNull { it.userId == uid }`). Logging out does not clear the queue. `VERIFIED[code]`
2. A rule violation (HTTP 4xx other than 408, 425, 429) drops the action and records a `Rejection` only in memory; after a restart the referee is not told. `VERIFIED[code]`
3. Any 5xx is treated as transient and retried forever in order, so a "poison" action that always returns 500 would block everything behind it (backoff caps at 60 s). `VERIFIED[code]` (`isTransientFailure`)
4. Actions older than 12 hours are replayed as if tapped 12 hours ago, distorting match time. `VERIFIED[sql]`
5. `referee_ops` rows are deleted after 7 days, so a very late duplicate could theoretically be applied twice. `VERIFIED[sql]` (very low likelihood)
6. `OptimisticMatch` simulates only status changes, extra-time start and goals. Cards, substitutions, saves and penalties show as pending rows but do not change the on-screen score. `NOT_SIMULATED` kinds (`revert`, `cancel`, `finish_as_draw`, `set_clock`) make the phase buttons wait for the sync. `VERIFIED[code]`
7. Roster changes, match edits, deletes, kick-off changes, assistant management, and photo uploads are not queued and fail immediately with an error. `VERIFIED[code]`
8. The queue file is plain JSON in app-private storage and is included in Auto Backup (see S8). `VERIFIED[code]`
9. If the refresh token has expired or been revoked while offline, queued actions cannot be sent until the referee signs in again; `SyncWorker` returns `Result.retry()` while no one is signed in. `VERIFIED[code]`
10. If the very first viewer fetch fails, polling does not start (Journey A failure mode).
11. Matches are deleted 3 days after finishing; actions queued for a purged match will be rejected ("Match not found").

---

## 11. What is packaged inside the APK

Inspected: `app/build/outputs/apk/debug/app-debug.apk` as it was at the start of the review (24,094,278 bytes; built 2026-11-10; `debuggable=true`). Its entry list matches the root `ScoreKeeper.apk` that was committed later (same 254 entries and sizes). The build-directory APK was rebuilt afterwards and now differs in one DEX file (`classes11.dex`), which does not change any conclusion here. It is a debug build: not minified, not release-signed. `VERIFIED[apk]`

| Content | What is there |
|---|---|
| Compiled code | 13 DEX files (`classes.dex` about 43.7 MB uncompressed, because there is no shrinking), including the app, Compose, Hilt, `supabase-kt`, Ktor, OkHttp, Firebase Messaging, WorkManager, Coil |
| Resources | `resources.arsc`, layouts, color state lists, `res/xml` (`backup_rules.xml`, `data_extraction_rules.xml`, `file_paths.xml`, `score_widget_info.xml`), widget layouts `res/layout/widget_score.xml` and `widget_score_preview.xml` |
| Native libraries | Only `libandroidx.graphics.path.so` for `arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64` (an AndroidX graphics helper) |
| Assets | No `assets/` directory |
| Databases or SQL | None packaged; no `.db`, `.sqlite`, `.sql` |
| Server or scripts | None: no `.js`, `.py`, `.ts`, no backend runtime |
| Config | `google-services.json` is not packaged as a file; the Google services plugin turns it into resource values (`INFERRED` from absence of the file in the APK and standard plugin behaviour). `BuildConfig` carries `SUPABASE_URL`, `SUPABASE_ANON_KEY`, `DEMO_MODE_DEFAULT`, `APPLICATION_ID`, `BUILD_TYPE`, `VERSION_CODE`, `VERSION_NAME`, `DEBUG` (field names only, from `app/build/generated/.../BuildConfig.java`). |
| Library metadata | Includes `androidx.sqlite` markers and `androidx.room.MultiInstanceInvalidationService` in the merged manifest. That is Room pulled in by WorkManager, not an app database. |
| Backend, server or database bundled? | No. There is no server, no database engine, and no backend runtime inside the APK. |

Packaging in plain language:

- **APK**: a zip containing compiled app code, resources and metadata. It is what a phone actually installs and runs. You can sideload it (`./gradlew installDebug`).
- **AAB** (Android App Bundle): a publishing format you upload to Google Play. Play then builds optimised APKs for each device (language, screen density, CPU). Users never install the AAB. No AAB exists in this workspace.
- **Supabase deployment**: a separate remote system you operate through the Supabase dashboard and CLI: the Postgres database with its migrations, Auth, Storage buckets, the Edge Function and cron jobs. It is deployed independently of the app and is not shipped in the APK.
- **Remote database**: the Postgres instance inside that Supabase project. The app reaches it only through Supabase's HTTP APIs.

---

## 12. Security observations

Ranked by severity. Evidence labels as above. No secret values are included. Findings that required read-only catalog checks are marked `VERIFIED[live]`; none were exploited.

### S1. HIGH: any signed-in user can promote themselves to admin (`VERIFIED[live]`; exploit path `INFERRED`, not tested)

- Policy `own profile update` on `public.profiles` is `FOR UPDATE USING (id = auth.uid())` with no `WITH CHECK` (live `pg_policies.with_check` is null). Role `authenticated` has `UPDATE` on every column of `profiles`, including `is_admin` (live `information_schema.column_privileges`). No trigger exists on `profiles` (live `pg_trigger`).
- `is_admin()` reads `profiles.is_admin`, and live policies `... admin all` (FOR ALL) on `matches`, `players`, all event tables, and `select` policies on `match_secrets` use it. The definer function `referee_op` also treats admins as owners of every match.
- Inference: a signed-in user can send a PostgREST `PATCH` on their own `profiles` row setting `is_admin = true`, then read and modify every match, read all join and assistant codes, and delete matches. Sign-up is open to anyone who can reach GoTrue with the public anon key (Auth settings `UNKNOWN`).
- Fix: `revoke update on public.profiles from anon, authenticated; grant update (username) on public.profiles to authenticated;` (or add a `WITH CHECK` plus a trigger that rejects changes to `is_admin`). Also revoke `INSERT`, `DELETE`, `TRUNCATE` from `anon` and `authenticated` on tables where no client path needs them.

### S2. MEDIUM: photo storage is permanently public, unauthenticated and never cleaned up (`VERIFIED[live]` policy and bucket; `VERIFIED[sql]` purge scope)

- `storage.objects` has an `INSERT` policy for `anon` and `authenticated` on bucket `player-photos` (public bucket, 2 MB, JPEG, PNG, WebP). Anyone with the public anon key can upload up to the project's storage quota. There is no per-user or per-IP limit visible, no virus or content checks, and objects cannot be overwritten or deleted by clients (no update or delete policy).
- `purge_expired_matches()` removes rows only. Photos remain after the match is purged, after the player withdraws, and after a match is deleted, even though the product states matches are deleted permanently 3 days after finishing. Images of people (possibly minors) remain at stable public URLs indefinitely. Storage cost grows unbounded.
- Fix: delete objects with the purge (a scheduled Edge Function using the Storage API, or a `storage.objects` delete from a definer function), require authentication or a signed upload token tied to a join, and set lifecycle rules.

### S3. MEDIUM: unvalidated user text and URLs flow to every viewer and into push notifications (`VERIFIED[sql]`)

- `join_match` stores `p_photo_url` as given and `p_name` with no length limit, callable by `anon`. Every viewer's app loads that URL through Coil (`PlayerAvatar`, `HighlightsImage.loadPhotos`), enabling tracking pixels and arbitrary-host fetches from viewer phones. `queue_player_match_alert` places the unbounded player name in a notification title.
- Player-follow keys are lower-cased names, so anyone can join a match with a famous name to trigger that name's followers' notifications.
- Fix: validate that `p_photo_url` is on your Storage host and path prefix, cap name length, strip control characters.

### S4. MEDIUM: low-entropy codes without throttling (`VERIFIED[sql]`)

- `join_token` and `assistant_token` are 6 characters from a 31-letter alphabet (about 887 million combinations), generated with `random()` (not a cryptographic generator), checked by anonymous (`get_join_info`, `join_match`) and authenticated (`join_as_assistant`) RPCs with no attempt limit in SQL. An assistant code gives write access to goals, cards and substitutions on a live match. Any project-level API rate limits are `UNKNOWN`.
- Fix: longer codes from `gen_random_bytes`, expiry after kick-off, attempt counters keyed by IP or user (through an Edge Function or Supabase rate limits).

### S5. MEDIUM: open anonymous write RPCs have abuse potential (`VERIFIED[sql]` `VERIFIED[live]` for grants)

- `register_device` / `follow` / `set_alert_prefs`: anyone can create unlimited `devices` and `follows` rows with arbitrary 20+ character strings and arbitrary targets. Each fake token adds work (and an FCM call) for every matching alert in `send-push`, which uses unbounded `Promise.all` per alert. Rows have no TTL (devices are removed only when FCM says a token is dead).
- `submit_feedback`: the per-email limit (5 per hour) is bypassed by changing the email, which is not verified. The table keeps email addresses indefinitely; no purge exists. `feedback` has no retention policy (privacy exposure).
- `my_follows(p_token)` returns follows for any token you present; tokens are effectively bearer secrets.
- Fix: put anonymous writes behind an Edge Function with rate limiting and CAPTCHA or Play Integrity, add TTL and caps per device, and delete old feedback.

### S6. MEDIUM: privileged and helper functions are executable more widely than intended (`VERIFIED[live]`)

- `purge_expired_matches()` is executable by `authenticated` in the live catalog. `retention.sql` revokes it, but `offline_ops.sql` later runs `grant execute on all functions in schema public to authenticated`, re-granting it. Any signed-in user can trigger a purge (which deletes data that is already expired, and `referee_ops` older than 7 days). The same blanket grant will expose every future function that is not explicitly revoked.
- Trigger helpers declared `SECURITY DEFINER` (`create_match_secret`, `handle_new_user`, `record_match_snapshot`, `queue_match_alerts`, `queue_new_match_alert`, `queue_player_match_alert`, `queue_red_card_alert`) are executable by `anon` and `authenticated`. Postgres refuses to run trigger functions outside a trigger (`INFERRED`: not tested here), so the practical risk is low, but the grant is unnecessary. Many invoker helpers (`add_goal`, `host_match`, `set_match_status`, ...) are executable by `anon`; they fail inside, but least privilege says revoke from `PUBLIC`.
- Fix: `revoke execute on all functions in schema public from public, anon, authenticated;` followed by explicit grants for the 20 RPCs the app uses (section 8 table), and `alter default privileges` to prevent regression.

### S7. MEDIUM: the push Edge Function is callable with the public anon key (`VERIFIED[code]` for the function; deployment settings `UNKNOWN`)

- `send-push` performs no check of its own. The cron job authenticates it with the anon key, the same public key shipped in the app. `supabase/config.toml` is absent, so the function's `verify_jwt` setting is not in source control: whether it is enforced is `UNKNOWN`. If it is on, anyone holding the anon key passes it.
- Impact is limited (it sends only due alerts and claims use `SKIP LOCKED`), but it allows cost and load amplification and timing interference. `INVALID_ARGUMENT` from FCM is treated as a dead token and deletes the device.
- Fix: pass a shared secret header checked inside the function (or use the service role from `pg_cron` via Vault), commit `supabase/config.toml`, and treat `INVALID_ARGUMENT` as a failure rather than deleting.

### S8. LOW to MEDIUM: Auto Backup and local plaintext (`VERIFIED[code]`)

- `allowBackup="true"` with the untouched template rule files means shared preferences (including the Supabase session JSON with access and refresh tokens, FCM token, follows) and `files/offline_ops.json` are eligible for Google cloud backup and device transfer. Restoring on another device may carry a refresh token and a stale FCM token (`INFERRED`).
- Session tokens, queue contents and the FCM token are stored unencrypted in app-private storage (no `EncryptedSharedPreferences`, no keystore usage found). Normal Android sandboxing protects them on non-rooted devices.
- Fix: set `android:allowBackup="false"` or add excludes for the session and queue; consider a custom `SessionManager` backed by Keystore.

### S9. LOW to MEDIUM: release hygiene (`VERIFIED[code]`)

- Release build has `isMinifyEnabled = false` and no `signingConfigs`; the only artifact built is a debuggable APK. No R8 shrinking or obfuscation; no CI.
- `google-services.json` is tracked in git both at the repo root and in `app/`, although `.gitignore` lists `app/google-services.json` (it was committed first, so the ignore has no effect). It contains the Firebase client API key and project identifiers (names only here). Whether that key is restricted by package name and SHA-1 in Google Cloud is `UNKNOWN`.
- `supabase/.temp/*` is tracked: project ref, organization id and pooler host. It carries no password (checked by pattern).
- No crash reporting or analytics (`VERIFIED[code]`), so production failures will be invisible.
- A debug-build `ScoreKeeper.apk` (24,094,278 bytes) is now tracked at the repository root (commit `350064a`). Anyone who can read the repository can install or decompile a debuggable, unobfuscated build that carries `SUPABASE_URL` and `SUPABASE_ANON_KEY` in `BuildConfig`. That is the same public key every released APK would carry, so the direct exposure is small, but binaries in git bloat history and a debuggable build should not be distributed. `VERIFIED[code]` (`git ls-files`)

### S10. LOW: the anon key and project URL are committed in a migration (`VERIFIED[sql]`)

- `supabase/migrations/20261104130000_push_cron.sql` embeds the project URL and the anon JWT (decoded `role` claim: `anon`). That key is intended to be public and also ships in every APK. Rotating it would require editing the cron job. Not a privileged credential. Anon-key exposure is acceptable only because RLS and definer-function checks carry the protection (see S1, S5, S6 for gaps).
- The service-role key is not in the repo or the APK. `FCM_SERVICE_ACCOUNT` is referenced by name only in `send-push/index.ts`; its presence and scope in function secrets is `UNKNOWN`. No `postgres://` connection string with a password exists in the workspace. `VERIFIED[code]`

### S11. LOW: transport security (`VERIFIED[code]`)

- All traffic is HTTPS and WSS by configuration (`SUPABASE_URL` begins with `https`; no `usesCleartextTraffic`; `targetSdk 35` blocks cleartext by default). No `networkSecurityConfig` and no certificate pinning; the system trust store applies. Acceptable for this app.

### S12. LOW: information exposed to anonymous users (`VERIFIED[sql]`)

- Snapshots store `to_jsonb(matches)`, so `viewer_matches` and `viewer_match_detail` expose `referee_id` (an auth user UUID) and all match columns to anyone. `match_officials` (email addresses) is restricted to owner, assistant or admin.

### S13. LOW: referee can bypass server rules by writing tables directly (`VERIFIED[live]` policies)

- Policies `matches referee update` and `... referee write` (FOR ALL) allow owners to `PATCH` any column directly (scores, status, `expires_at`), bypassing `referee_op` rules, and to extend retention indefinitely. This affects integrity of their own matches only, but it contradicts the "rules enforced in SQL" design.
- Fix: replace direct write policies with column-restricted grants or route writes through functions only.

### S14. LOW: custom URL scheme (`VERIFIED[code]`)

- `scorekeeper://` is a custom scheme on an exported Activity. Any app or web page can launch it with a match id or join code, and another app can register the same scheme. No App Links verification. The inputs are only passed as ids to RPCs. No sensitive action runs from a link.

### S15. INFO: logging (`VERIFIED[code]`)

- Only `Log.i` lines with counts and state messages (`OfflineSync`, `SyncWorker`). No tokens, emails or keys are logged. Error messages from the server are shown to users via `friendlyError`.

### S16. INFO: SECURITY DEFINER hygiene (`VERIFIED[live]`)

- All definer functions in the live catalog pin `search_path=public`, which is correct. Invoker functions do not pin it; they run with caller rights.

### S17. INFO: auth configuration (`UNKNOWN`)

- Email confirmation, sign-up enablement, password policy and CAPTCHA are dashboard settings. The client code assumes confirmation is required.

---

## 13. Architecture diagrams

### 13.1 System context and components

```mermaid
flowchart LR
    subgraph Phone["Android phone"]
        UI["Compose UI and ViewModels"]
        REPO["Repositories and SyncEngine"]
        SDK["supabase-kt client over OkHttp"]
        WM["WorkManager jobs"]
        PS["PushService"]
        WG["Home-screen widget"]
        UI --> REPO --> SDK
        WM --> REPO
        PS --> WG
        WG --> REPO
    end
    subgraph SB["Supabase project (managed cloud)"]
        PGRST["PostgREST /rest/v1"]
        AUTH["Auth GoTrue /auth/v1"]
        RT["Realtime /realtime/v1"]
        STG["Storage /storage/v1"]
        PG[("Postgres: tables, RLS, SQL functions, triggers")]
        CRON["pg_cron and pg_net"]
        EF["Edge Function send-push"]
        PGRST --> PG
        AUTH --> PG
        RT --> PG
        STG --> PG
        CRON --> PG
        CRON --> EF
        EF --> PG
    end
    subgraph G["Google"]
        FCM["Firebase Cloud Messaging"]
        OAUTH["Google OAuth token endpoint"]
        PLAY["Google Play and Play services"]
    end
    SDK -->|"HTTPS and WSS"| PGRST
    SDK -->|"HTTPS"| AUTH
    SDK -->|"WSS"| RT
    SDK -->|"HTTPS"| STG
    EF --> OAUTH
    EF --> FCM
    FCM --> PLAY --> PS
    PLAY -.->|"installs app"| Phone
```

### 13.2 Deployment view

```mermaid
flowchart TB
    DEV["Developer machine: Android Studio, Gradle, Supabase CLI, .env"]
    subgraph DEVICE["User device"]
        APK["Installed app package com.dev.scorekeeper"]
        PROC["App process: ART, Compose, Hilt"]
        DATA["App-private data: SharedPreferences, offline_ops.json, WorkManager DB, cache"]
        GPS["Google Play services: FCM client"]
        LAUNCH["Launcher: widget host"]
        APK --> PROC --> DATA
        GPS --> PROC
        PROC --> LAUNCH
    end
    subgraph SUPA["Supabase cloud, region INFERRED AWS ap-southeast-2"]
        EDGE["API layer: PostgREST, GoTrue, Realtime, Storage"]
        DBS[("Postgres 17")]
        FN["Edge Runtime: send-push"]
        OBJ[("Storage objects: player-photos")]
        EDGE --> DBS
        EDGE --> OBJ
        DBS -->|"pg_cron then pg_net"| FN
        FN --> DBS
    end
    subgraph GOOG["Google"]
        FIRE["Firebase project: FCM"]
        STORE["Google Play: distribution UNKNOWN"]
    end
    DEV -->|"gradlew installDebug or AAB upload"| APK
    DEV -->|"supabase db query and migrations, function deploy"| SUPA
    STORE -.-> APK
    PROC -->|"HTTPS and WSS, anon key or user JWT"| EDGE
    FN -->|"OAuth and messages:send"| FIRE
    FIRE --> GPS
```

### 13.3 Data stores

```mermaid
flowchart LR
    subgraph LOCAL["On the phone"]
        P1[("SharedPreferences settings: demo_mode, dark_theme, silent_notifications")]
        P2[("SharedPreferences push: token, follows, alerts_off")]
        P3[("SharedPreferences offline_sync: offset")]
        P4[("SharedPreferences score_widget: last widget snapshot")]
        P5[("Supabase session: sb-url-session key in SharedPreferences, location INFERRED")]
        F1[("files/offline_ops.json: queued referee actions")]
        W1[("WorkManager internal SQLite: scheduled jobs")]
        C1[("Cache: Coil images, cache/reports PDF, cache/share PNG")]
        M1[("MediaStore Pictures/ScoreKeeper: saved highlights")]
        MEM[("In memory only: ViewModel state, polled data, rejections, withdraw token")]
    end
    subgraph REMOTE["In Supabase"]
        T1[("matches, players, goal_events, card_events, substitution_events, penalty_events, save_events")]
        T2[("match_snapshots: delayed viewer state")]
        T3[("match_secrets, player_secrets, match_assistants, referee_ops")]
        T4[("devices, follows, push_outbox, kickoff_reminders")]
        T5[("profiles and auth.users")]
        T6[("feedback")]
        T7[("Storage bucket player-photos")]
    end
    F1 -. "replayed by referee_op" .-> T1
    P2 -. "follow, set_alert_prefs" .-> T4
    P5 -. "JWT" .-> T5
    C1 -. "photos from" .-> T7
```

---

## 14. Identified architectural risks and recommendations

Prioritised. P0 means fix before real users; P1 soon; P2 planned; P3 housekeeping.

| Priority | Risk | Recommendation |
|---|---|---|
| P0 | S1 self-promotion to admin through `profiles` | Revoke column or table `UPDATE` on `profiles` from `authenticated`; grant only `username`; add a regression test (a script that signs in as a normal user and attempts the update, run against a staging project, not production). Check the live `profiles.is_admin` values for unexpected admins using the dashboard. |
| P1 | S6 blanket function grants | Revoke `EXECUTE` from `PUBLIC` on all functions, re-grant the 20 app RPCs explicitly, set `alter default privileges ... revoke execute on functions from public`, and check `purge_expired_matches` is service-only. |
| P1 | S2 photo lifecycle and anonymous uploads | Delete photos with the match purge, restrict uploads to a join flow with a signed upload URL or an Edge Function, validate the host and path in `join_match`, and document retention. |
| P1 | S3, S4, S5 anonymous abuse surface | Front anonymous writes with an Edge Function that rate-limits and uses Play Integrity or CAPTCHA, add length caps and URL validation, lengthen codes with a cryptographic generator, add TTL and size caps for `devices`, `follows`, `feedback`. |
| P1 | S7 `send-push` trust and `verify_jwt` | Commit `supabase/config.toml`; require a secret header; do not delete devices on `INVALID_ARGUMENT`; limit concurrency per alert; record failures. Confirm in the dashboard that the function is deployed and that `FCM_SERVICE_ACCOUNT` is set. |
| P1 | Release readiness | Enable R8 and resource shrinking, add a release `signingConfig` read from outside the repo (Play App Signing), build an AAB, remove `google-services.json` and `supabase/.temp` from git tracking (and restrict the Firebase API key in Google Cloud), add a CI pipeline that runs unit tests and lint. |
| P2 | Viewer polling is not lifecycle-aware and runs 3 RPCs per 5 s | Gate collection with `repeatOnLifecycle(STARTED)` or `collectAsStateWithLifecycle` plus `WhileSubscribed`, back off when idle, pause when the screen is off. Consider caching `viewer_matches` at an edge or a short-TTL view if viewer counts grow. Realtime is not used for viewers because it would leak live changes, which is a sound reason to keep polling. |
| P2 | First-fetch failure kills polling | Retry the initial fetch inside `pollingQuery` (the later failures already retry). |
| P2 | No offline cache for viewers | Persist the last match list and detail (Room or a JSON file) and show them marked stale. |
| P2 | Offline queue gaps | Persist rejections, clear or warn on queue entries for other users, add a poison-op policy (cap retries for repeated 5xx), and queue roster edits if offline use matters. |
| P2 | S8 backup and token storage | Disable or restrict Auto Backup; consider Keystore-backed session storage. |
| P2 | Schema drift and reproducibility | `schema.sql` is stale and syntactically broken. Generate a baseline from the live database (`supabase db dump`), keep migrations as the only source of truth, commit untracked migrations, and keep `config.toml` in git. Verify deployed function bodies match the repository (this review only compared signatures and privileges). |
| P2 | Push reliability | Latency is 30 to 60 s plus FCM; failed alerts are never retried; one function invocation handles 20 alerts and loops over tokens with unbounded `Promise.all`; the function imports `supabase-js` from `esm.sh` at run time. Vendor or pin the dependency, batch, and add a failure counter. |
| P3 | Observability | No crash reporting or analytics. Add a crash reporter and server logs review; enable Supabase log retention and alerts on the `send-push` cron. |
| P3 | S12, S13, S14 information exposure and direct table writes | Strip `referee_id` from viewer JSON, restrict owner `UPDATE` columns, consider App Links for share URLs. |

---

## 15. Final explanation in simple terms

If you come from DevOps and backend work, think of the app as a thick API client with a small durable job queue.

- The APK is a zip of compiled client code. The phone runs it like a desktop app: your UI, state and some local logic live in one app process. There is no server inside it.
- Your "backend" is not a service you run. It is Supabase: Postgres exposed as a REST API by PostgREST, plus a managed auth service, a websocket service, an object store, scheduled jobs (`pg_cron`) and one small serverless function. Almost all your rules are SQL functions and triggers in the `supabase/migrations` folder. The app calls them like `POST /rest/v1/rpc/<name>`.
- Authentication is a JWT. Viewers use the public anon key and have no account. Referees sign in and the SDK stores a session on the phone. Row-level security and the functions decide what each role may do. That is why the database policies matter so much: they are the real API gateway.
- Viewers see data 30 seconds late on purpose. A trigger writes a snapshot of every match change, and the `viewer_*` functions read the snapshot from 30 seconds ago.
- Push alerts are a pipeline: a database trigger writes to an outbox table, a cron job every 30 seconds calls the Edge Function, the function asks Google's FCM to deliver, and the phone builds the notification itself.
- Offline: viewers have no cache, so they need a connection. Referees have a local write-ahead queue (a JSON file plus WorkManager) that replays actions in order with a unique id, so the server never applies one twice.
- WorkManager is Android's built-in job scheduler. It plays the role of cron for the phone: "run this when the network is available, retry with backoff, survive reboots".
- Process lifecycle: Android can kill the app process at any time. Anything in memory (view models, polling) disappears. Anything in preferences or files survives. The app is rebuilt from scratch on next launch or when a push arrives.
- The biggest thing to fix first: a signed-in user can currently make themselves an admin through the `profiles` table.

### Method note

Read-only checks against the linked project used only `supabase db query --linked` on catalog views. The Supabase CLI prints "Initialising login role..." when it does this, which means it creates or reuses a temporary CLI login role in the project (a side effect of the tool, not of the queries). No application rows were selected, no writes were made, no functions were invoked, no Edge Function was called, and no build, install, `adb` or device action was run. The only file created is this one.
