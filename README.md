# LoveTrack

Private two-person Android app. Installed by sideloading the APK (no Play Store).

**Features**
- **Live map:** your partner's position, battery level, last seen time, and distance from you.
- **Route (last 12 h):** draw your partner's recent path on the map.
- **Thinking of you ♥:** a button that sends your partner a notification.
- **Chat:** messages between the two of you, with notifications.
- **Places:** save spots like Home or Work. Your partner is notified when you arrive or leave.
  A place can be marked *hide my location*, so nothing is shared while you're inside.
- **Quiet hours:** stop sharing between set hours, such as overnight.
- **Stop sharing** at any time. When sharing is off, no location, route, or place data is sent.

Stack, all free:
- **Database:** Supabase free tier (hosted Postgres, reached over HTTPS)
- **Auth:** Supabase anonymous sign-in (no accounts to create)
- **Map:** OpenStreetMap tiles through osmdroid (no API key)
- **Location:** Android FusedLocationProvider in a foreground service

## One-time setup

### 1. Supabase
1. Create a free project at https://supabase.com.
2. **Authentication → Sign In / Providers** → enable **Anonymous sign-ins**.
3. **SQL Editor → New query** → paste `supabase/schema.sql` → **Run**.
4. **Project Settings → API** → copy the **Project URL** and the **anon public** key.
5. Put them in `local.properties`:
   ```
   SUPABASE_URL=https://your-project.supabase.co
   SUPABASE_ANON_KEY=your-anon-key
   ```
   The anon key is meant to ship inside the app. Row Level Security in `schema.sql` is what
   keeps the data private.

### 2. Build
- Open this folder in **Android Studio** (Ladybug or newer) and let it sync. It creates the
  Gradle wrapper on import.
- Or run `scripts/setup.sh`, which checks everything, prompts for the Supabase values, builds
  the APK, and installs it on phones connected over USB.
- APK output: `app/build/outputs/apk/debug/app-debug.apk`

### 3. Install on both phones
- USB debugging on: `adb install -r app/build/outputs/apk/debug/app-debug.apk`
- Or copy the APK to each phone, allow "Install unknown apps", and open it.

## Using it
1. Open the app on both phones and grant location. Choose **Allow all the time** so sharing
   works with the screen off. Also turn off battery optimization for LoveTrack. Samsung,
   Xiaomi and similar phones kill background apps otherwise.
2. Person A taps **Create a code** and sends the 6-character code to Person B.
3. Person B enters it and taps **Join**.
4. Both phones now show each other on the map. A status notification stays visible while the
   app is paired. **Stop sharing my location** turns sharing off without unpairing.
5. Use the **Places** tab to set up quiet hours and save places (for example, stand at home and
   tap "Save my current spot as this place"). Places are saved per pair.

## How it works
- `pairs` and `members`: one pair per code, with at most two members. Each phone writes its own
  member row (latest location) about every 15 s while sharing.
- `pings`, `messages`, `places`, `place_events`, `track_points`: the feature tables. All are scoped
  to a pair by `pair_code`.
- `create_pair()` and `join_pair(code)` are Postgres functions called over RPC, enforcing the
  two-person limit.
- Row Level Security: a phone can read only its own pair's rows. It can write only its own location,
  its own pings, messages, and events, and only delete places and route points it created.
- The background service runs while the app is paired. It uploads location when sharing is on,
  and polls for pings, messages and place events, so notifications work even with sharing off.
  The map and chat poll Supabase every 10 s and 4 s respectively. There is no realtime subscription.
- Route points are recorded once a minute and deleted after 24 hours.

## Free-tier notes
- A Supabase free project **pauses after about a week without activity.** Open the dashboard and
  click "Restore" if the app says it can't reach the server.
- Free-tier limits (500 MB database, generous API quotas) are far above two people's use.
- OpenStreetMap tiles are free for light personal use under the OSM tile usage policy.

## Known limitations
- Notifications are delivered by the app's background service, not by Google push. If Android or
  the phone maker kills the app, notifications stop until it's opened again. Battery-optimization
  exemptions (in step 1 above) help.
- Places and location are checked on each GPS fix, so arrival alerts can lag by up to 15 s.
- Pairing is tied to the install. Reinstalling or clearing app data creates a new anonymous
  user, so you'd need to re-pair. Adding email or Google sign-in would fix that.
- Updates are about every 15 seconds, and the partner view refreshes every 10 seconds. That keeps
  battery use reasonable, but isn't real-time.
- The APK is signed with the debug key, which is fine for two phones but not for the Play Store.
- `supabase/schema.sql` has not been run against a live Supabase project from here. If the SQL
  editor reports an error, paste it back and I'll fix the schema.

## Round 2 features

- **On my way:** set Walking, Driving, or Running late from the Map's Status button. Your partner sees it with a rough ETA (straight-line distance). It expires after 2 hours.
- **Low-battery alert:** your partner gets a notification once when their phone reaches 15% or below.
- **SOS:** hold the red SOS button on the Map and confirm. Your partner gets a loud alert with your location, and it stays on screen until one of you taps "Mark as safe".
- **Shared moments:** the Moments tab shares photos with a caption. Photos are compressed, stored in a private Supabase Storage bucket, and pinned on the map where they were taken.
- **Relationship counter:** set "Together since" and an anniversary in Settings. The Map shows the days together and the countdown to the anniversary.

**Setup:** re-run `supabase/schema.sql` in the Supabase SQL Editor. It adds the status columns, the dates, the SOS and moments tables, the photo storage bucket, and the policies for them.
