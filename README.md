<p align="center">
  <img src="assets/logo.svg" alt="LoveTrack" width="520">
</p>

<p align="center">
  <b>Live location, chat, and little moments, shared privately between two people.</b><br>
  Android · Jetpack Compose · Supabase · OpenStreetMap · No Play Store, no Google services
</p>

<p align="center">
  <img alt="Platform" src="https://img.shields.io/badge/platform-Android%2026%2B-C2185B">
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-2.0-7F52FF">
  <img alt="Compose" src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4">
  <img alt="Backend" src="https://img.shields.io/badge/backend-Supabase%20free%20tier-3ECF8E">
  <img alt="Use" src="https://img.shields.io/badge/use-private%20(two%20people)-9C27B0">
</p>

---

## ✨ What it does

| | Feature | What it means |
|---|---|---|
| 🗺️ | **Live map** | See your partner's position, battery, last-seen time, and distance from you. Starts on the Philippines. Follow mode turns on only when you tap **Center**. |
| 🛤️ | **Trail** | Draws your partner's route over the last 12 hours, updating live. |
| 💗 | **Thinking of you** | Sends a ping. The receiver gets a heart burst and a chime. |
| 🚶 | **On my way** | Set *Walking*, *Driving*, or *Running late*, with a rough ETA. Expires after 2 hours. |
| 📌 | **Meet-up pin** | Drop a pin at your spot with a time (30 min, 1 h, or 2 h). Both of you are marked arrived within 100 m. |
| 🏠 | **Home-safe check-in** | Mark a place as *home*. Arriving there sends "🏠 Home safe" to the chat. |
| 📍 | **Places** | Save spots such as Home or Work, with arrival and departure alerts. A place can be hidden, so your location isn't shared inside it. |
| 🆘 | **SOS** | Hold the red button and confirm. Your partner gets a loud alert with your location until one of you marks it safe. |
| 🔋 | **Low-battery alert** | Your partner is notified once when your phone reaches 15%. |
| 💬 | **Chat** | Text, **photos**, **videos**, and **hold-to-record voice notes** (up to 60 s). |
| 📷 | **Moments** | A shared photo gallery with captions. You can delete your own moments. |
| 💞 | **Our dates** | A *together since* counter and an anniversary countdown on the map. |
| 📊 | **Weekly recap** | Distance walked together, hearts, messages, place visits, and moments from the last 7 days. |
| ⏸️ | **Privacy controls** | Pause sharing any time, set quiet hours, and hide sensitive places. Nothing is shared while paused. |

## 🎨 Design

A rose-and-blush theme in light and dark mode. The top bar shows who you're connected with, every card shares one style, and the main action is a gradient pill. The launcher icon matches the logo above.

**Launch:** the system splash shows the logo's heart on the app's background. A short intro then plays the beating-heart GIF (`app/src/main/res/raw/heartbeat.gif`) before fading into the app. The GIF animates on Android 9 and later.

**Privacy:** see [PRIVACY.md](PRIVACY.md) for what's collected, who can see it, and how to delete it.

## 🧱 Stack

| Layer | Choice | Cost |
|---|---|---|
| Database, auth, storage, realtime | [Supabase](https://supabase.com) free tier (Postgres, anonymous auth, RLS, Realtime, Storage) | Free |
| Map | [OpenStreetMap](https://www.openstreetmap.org) tiles through [osmdroid](https://github.com/osmdroid/osmdroid) | Free, no API key |
| Location | Android `FusedLocationProviderClient` in a foreground service | Free |
| UI | Jetpack Compose with Material 3 | Free |

---

## 🚀 Setup

### 1. Supabase
1. Create a free project at [supabase.com](https://supabase.com).
2. **Authentication → Sign In / Providers** → enable **Anonymous sign-ins**.
3. **SQL Editor → New query** → paste the whole of [`supabase/schema.sql`](supabase/schema.sql) → **Run**.
   Re-run it after any update. Each round of features adds to the file.
4. **Project Settings → API** → copy the **Project URL** and the **anon public** key.
5. Add them to `local.properties`, which is git-ignored:
   ```properties
   SUPABASE_URL=https://your-project.supabase.co
   SUPABASE_ANON_KEY=your-anon-key
   ```
   The anon key is meant to ship inside the app. Row Level Security is what keeps the data private.

### 2. Build
- **Android Studio** (Ladybug or newer): open this folder and let Gradle sync.
- **Command line:** `scripts/setup.sh` checks your tools, asks for the Supabase values, builds the APK, and installs it on phones connected over USB.
- APK output: `app/build/outputs/apk/debug/app-debug.apk`

### 3. Install on both phones
- With USB debugging on: `adb install -r app/build/outputs/apk/debug/app-debug.apk`
- Or copy the APK to each phone, allow **Install unknown apps**, and open it.

---

## 📱 Using it

1. **Grant location.** Choose **Allow all the time** so sharing works with the screen off. Also turn off battery optimization for LoveTrack. Samsung, Xiaomi, and similar phones otherwise stop background apps.
2. **Pair.** Person A taps **Create a code** and sends the 6-character code. Person B enters it and taps **Join**.
3. **Set up the extras.** In **Settings**, add your *Together since* date, your anniversary, and any quiet hours. In **Places**, save spots (stand at home and tap *Save my current spot*). Tick *This is home* for the place that should send a Home-safe check-in.
4. **Chat.** Use 📷 for a photo and 🎬 for a video. Hold 🎤 to record a voice note, and let go to send.
5. **Pause** sharing from the Map at any time. Pausing doesn't unpair you.

---

## 🔧 How it works

- **Data model.** `pairs` and `members` hold one pair per code, with at most two members. Each phone writes its own latest location about every 15 seconds while sharing.
- **Feature tables.** `pings`, `messages` (with media kind and path), `places`, `place_events`, `track_points`, `sos_alerts`, `moments`, `meetups`, `meetup_arrivals`, and `daily_distance`. All are scoped by `pair_code`.
- **Security.** Row Level Security lets a phone read only its own pair's rows, and write only its own location, pings, messages, and events. Photos and videos live in private buckets (`moments`, `chat-media`) under a folder named for the pair, and are served through short-lived signed URLs.
- **Realtime.** The partner's location, route, and pings arrive over Supabase Realtime. Chat polls every 4 seconds, and the main refresh runs every 10 seconds as a fallback.
- **Background service.** While paired, the foreground service uploads location when sharing is on. It also checks for pings, messages, place events, meet-up arrivals, and SOS alerts, so notifications work even with sharing paused.
- **Route history.** Track points are kept for 24 hours and pruned about hourly.

---

## ⚠️ Limits and notes

- **Free-tier pause.** A Supabase free project pauses after about a week without activity. If the app says it can't reach the server, open the dashboard and click **Restore**.
- **File sizes.** Chat and moment uploads are capped at **50 MB** per file. Photos are compressed to 1600 px. Videos are not compressed. Voice notes are capped at **60 seconds**.
- **Storage access.** Any member of a pair can remove files in that pair's storage folder. Deleting a moment row is limited to its creator.
- **Notifications** come from the app's background service, not from Google push. If the phone's maker kills the app, notifications stop until it's opened again. The battery exemption in setup helps.
- **Arrival timing.** Places, meet-ups, and Home-safe are checked on each GPS fix, so they can lag by up to about 15 seconds.
- **Pairing is tied to the install.** Reinstalling or clearing app data creates a new anonymous user, so you'd need to pair again. Email or Google sign-in would fix that.
- **Debug signing.** The APK uses the debug key. That's fine for two phones, but it isn't for the Play Store.
- **Not verified end to end.** Chat media, meet-up arrivals, the Home-safe check-in, and recap numbers were built and compiled, and the screens open without crashing. They haven't yet been tested with two live phones.

---

<p align="center">
  Made for two. Keep it private. 💗
</p>
