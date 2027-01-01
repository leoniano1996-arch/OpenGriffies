# OpenGriffies on Android

OpenGriffies for Android brings Sniffies and Grindr into one app. The current build is
**0.4.0** (version code 6). It needs Android 8.0 or newer and the package name
is `website.ctrlaltorion.opengriffies`.

- Download: [`releases/app.apk`](../releases/app.apk)
- Install guide: [Install on Android](install-android.md)
- Source code: [`android/`](../android) in Kotlin (Gradle project)

## Install

The app is not on Google Play. Install the signed APK directly on the phone, or
use `adb install releases/app.apk`. See [Install on Android](install-android.md)
for the full steps.

To build it yourself, open `android/` in Android Studio, or run
`./gradlew assembleStandardRelease` in `android/` with JDK 17 and the Android SDK.

## Features

Android now has the same features as the iPhone app:

### Nearby grid

- Sniffies and Grindr profiles in one grid, nearest first.
- Filters for photo, online, network, distance, height, weight, body, position
  and tribes.
- **Age slider**: a two-thumb slider sets the youngest and oldest age (18 to
  99+).
- **Online glow**: when a person is online, their name glows soft light green.
  There is no online dot.
- **Network logos**: a tiny Sniffies or Grindr logo sits in a small dark circle
  at the top left of each card. Turn **Show network logos** off in Accounts to
  show plain small text instead.
- Live location, a pinned location on a map, or the account location.

### Profile and map

- Photos, about text, stats and tags, Message and Block.
- **Location card**: shows the distance, neighborhood and a map of the shared
  or approximate location. Tap it to open the map and get directions.
- Tap a chat header to open that profile.
- **Harem**: save profiles to the phone. UID, photos and info persist after a
  block and after you sign in to a new account.

### Chats and alerts

- Both inboxes merged, newest first, with unread badges.
- Text and photo messages, seen receipts, first messages and photo sending on
  both networks.
- **Bark alerts**: send new messages to Bark. Turn **Include message text in
  alerts** off to keep the sender name but hide the message body.
- **Away AI** replies and a per-chat AI toggle.
- **Stay active in the background**: keeps the app polling for alerts, Bark
  pushes and Away AI while it is not on screen. Android shows a small ongoing
  notification for this. It uses more battery. Android may also ask for
  notification permission.

### Grindr sign-in and recent views

- Sign in with the Grindr email and password. If Grindr asks for a code, enter
  the phone country code, number and SMS code in the app.
- **Recent views** shows who viewed your Grindr profile, with the total count.
  Profiles open when unlocked. Locked previews are shown in a grid, and any
  that match a profile already loaded on the grid or in chats open as full
  profiles.

### Places and Community

- Sniffies places nearby, place pages, who is there, Place Wall and directions.
- Community global chat for your area, with open profile, Harem, copy link and
  paste link from a profile link.

### Home screen widgets

Add these OpenGriffies widgets from your Android home screen:

- **Inbox** — unread chats and online count.
- **Chats** — recent conversations.
- **OpenGriffies logo** — small logo widget with unread count.
- **Recap** — profile, chat and Grindr view counts.

Widgets show online names with the green glow, network logos (or plain text
when logos are off), and unread badges. Tap a chat to open it in the app.

Choose a neon-on-black widget theme in **Accounts → Widgets and chat markers**:
Neon Cyan, Neon Pink, Neon Violet, Neon Lime, Neon Orange or **Custom color…**
for any color you pick.

Each Sniffies account and the Grindr account has its own color. Tap the color
swatch and pick a preset or **Custom color…** for any color.

The Community chat uses a Premium account for reading and posting when one is
linked, even if a non-Premium account was added first.

## Privacy and storage

- Sign-ins and AI keys stay in the app's private storage on this phone.
- Privacy mode blurs every photo until tapped.

## Not affiliated

OpenGriffies is an unofficial client. It is not affiliated with Sniffies or Grindr.
