# MovieLink

Share a video from your Android phone. Your friend watches it in a web browser from any network, without installing anything.

## Features
- Server and Cloudflare tunnel built into the app
- Watch link that works on Wi-Fi and mobile data
- "Make smaller" option (720p or 480p) for slow upload speeds
- Seeking supported in the browser player

## How to use
1. Install the app and select a video.
2. If asked, choose 720p, 480p or keep the original.
3. Tap **Start Server** and wait for the link.
4. Send the link to your friend and keep the app running.


## Requirements
- 64-bit (arm64) Android phone, Android 7 or newer
- Internet on the host phone: about 2.5 Mbps upload for 720p, 1.2 Mbps for 480p

## Project structure
| Folder | Contents |
|---|---|
| `app/` | Android app (Kotlin and Java) |
| `native/` | Built-in movie server (Go) and cloudflared build notes |
| `relay-server/` | Older standalone Node.js server (not needed by the app) |

## Build
Open the project in Android Studio and build the debug APK. A `debug.keystore` is needed in the project root. See `native/README.md` to rebuild the bundled programs.

## Limitations
- Uses Cloudflare Quick Tunnels, which are meant for testing, with no uptime guarantee. Cloudflare's free service is not intended for video streaming.

- The link changes each time the server starts.
- MP4 with H.264 video and AAC audio works best.
- "Make smaller" requires AAC audio.

## Third-party software
Includes [cloudflared](https://github.com/cloudflare/cloudflared), licensed under Apache 2.0. See `native/cloudflared/LICENSE`.

## Usage
Share only videos you own or have permission to share.
