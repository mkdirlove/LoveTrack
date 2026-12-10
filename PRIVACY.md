# LoveTrack Privacy Policy

**Effective date:** 2026-12-10

LoveTrack is an app for two people who choose to share their location and messages with each other. This policy explains what the app collects, why, who can see it, and how to delete it.

## 1. What we collect

| Data | Why | Who can see it |
|---|---|---|
| **Account:** email address and an encrypted password (guests have neither) | To sign you in on any phone | You. Supabase stores it. The app never keeps your password. |
| **User ID:** a random ID created for each account or guest | To link you to your pair | Your partner sees it only as a member of your pair. |
| **Location:** latitude, longitude, accuracy, timestamp, and battery level | To show your partner where you are | Your partner, only while sharing is on |
| **Route history:** your recent location points | For the 12-hour trail on the map | Your partner, only while sharing is on |
| **Places:** names and coordinates you save, such as Home | For arrival and departure alerts | Your partner. Places you mark *hidden* are never shared. |
| **Status and dates:** On my way, late, "together since", anniversary | For the map counter and status | Your partner |
| **Messages, pings, and SOS alerts** | For chat, "Thinking of you", and emergency alerts | Your partner |
| **Photos, videos, and voice notes** you send in chat or as moments | For sharing | Your partner |
| **Meet-up pins and weekly recap totals** (distance, hearts, messages, place visits, moments) | For planning and the weekly summary | Your partner |

LoveTrack doesn't use advertising, analytics, or tracking SDKs, and it doesn't sell or rent data.

## 2. Permissions the app asks for

- **Location, including background location.** Needed to share your position while the screen is off. You can pause sharing or set quiet hours at any time. Nothing is shared while paused.
- **Notifications.** For pings, messages, arrivals, low-battery alerts, and SOS.
- **Microphone.** Only when you hold the microphone button to record a voice note.
- **Photos and videos.** Only the files you choose through the system picker.

## 3. Who we share data with

- **Your partner**, and nobody else, sees the data above.
- **Supabase** hosts the database, authentication, and file storage. Data passes through Supabase's servers. See [supabase.com/privacy](https://supabase.com/privacy).
- **OpenStreetMap** tile servers serve the map images. Your device contacts them when the map loads, so they can see your IP address. See [osmfoundation.org/wiki/Privacy_Policy](https://osmfoundation.org/wiki/Privacy_Policy).
- **Google Play services** provides the location API on your phone. Google handles that data under its own policy.

We don't share data with anyone else, and we don't use it for advertising.

## 4. How long we keep it

- **Route points** are deleted after 24 hours.
- **Location** is replaced as you move. Only the latest position is kept, apart from the route points above.
- **Daily distance totals** (used for the weekly recap) are kept until you delete your account. The recap itself is calculated when you ask for it and isn't stored.
- **Places, messages, photos, videos, voice notes, and meet-ups** are kept until you delete them or delete your account.
- **Guest accounts** stay on the server until you delete them or the app's data is cleared. Clearing app data on a guest account leaves no way to recover that account.

## 5. Your choices

- **Pause sharing** at any time from the Map or Settings.
- **Set quiet hours** to stop sharing on a schedule.
- **Hide a place** so it's never shared.
- **Delete your moments.** You can delete any moment you posted.
- **Delete your account.** In **Settings → Account → Delete account**. This removes your account, your membership in your pair, and your messages, places, moments and other data from the database. It can't be undone.

  **Known gap:** photos, videos and voice notes you sent are *not yet* removed from storage automatically. Your partner can still see them. This is on the TODO list.
- **Sign out** on a phone. This clears the phone but leaves your account and data on the server.

## 6. Security

Data travels over HTTPS. Each user can read only their own pair's data, enforced by Row Level Security in the database. Photos, videos, and voice notes are stored in private buckets and served through short-lived links.

No system is perfectly secure. Keep your password private, and use a password you don't use elsewhere.

## 7. Children

LoveTrack is for adults. Don't use it if you're under the age of consent where you live.

## 8. Changes

If this policy changes, the new version will be committed to this file, and the effective date above will be updated.

## 9. Contact

Questions or requests about your data: **[contact email to be added by the app owner]**.
