# MovieLink 1.3

No laptop, no Termux, no settings. The server and Cloudflare are inside the app.

## For the person using it
1. Install MovieLink-v1.3.apk (if Android refuses, uninstall the old MovieLink first).
   Android may warn about an app from outside the Play Store; allow it.
2. Open the app and select a movie.
3. Tap **Start Server** and wait up to about 30 seconds.
4. Share the link. Keep the app running (the notification stays) while the friend watches.
   Set the app's battery setting to "Unrestricted" so Android does not stop it.

## Make video smaller
When a heavy video is selected, the app asks to make a lighter copy: **720p** (needs about 2.5 Mbps
upload) or **480p** (about 1.2 Mbps). Wait for it to finish, then tap Start Server. Keep the app open
meanwhile; a long movie can take a long time. The original file is not changed. Only one lighter copy
is kept, inside the app. It works when the sound is AAC (usual for MP4).

## What affects speed
If you keep the original, it is sent at full quality from the phone's own internet. The phone's **upload**
speed must be higher than the movie's bitrate (about: file size in GB x 8000 / length in seconds = Mbps).
Example: a 1 GB, 2 hour movie needs about 1.1 Mbps; a 4 GB one needs about 4.5 Mbps.
MP4 with H.264 video and AAC audio works best. MKV files with AC3/DTS audio play without sound.
The viewer has no quality menu; the person sharing chooses the size before starting.

## Needs
A 64-bit Android phone (arm64), Android 7 or newer. The link changes every time the server is started.

## Before giving it to many people
The app uses Cloudflare's free "quick tunnel". Cloudflare says it is for testing only, with no uptime
guarantee, and its terms do not allow video streaming through its free service. It can be limited or
blocked at any time. For a real product you need your own paid streaming/relay server.
