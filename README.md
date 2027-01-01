# OpenGriffies

<p align="center">
  <img src="images/opengriffies-logo.png" alt="OpenGriffies neon logo" width="260">
</p>

**Sniffies + Grindr. One grid.**

OpenGriffies is an open-source, unofficial mobile client for Sniffies and Grindr. It brings both services into one app, with features that may otherwise require a paid membership, plus a few extras of its own.

OpenGriffies is not affiliated with Sniffies or Grindr.

[Download for iPhone](releases/app.ipa) · [Download for Android](releases/app.apk) · [Build from source](#build-from-source) · [Donate](#donate)

## Previews

<p align="center">
  <img src="images/preview-grid.png" alt="Nearby grid" width="250">
  <img src="images/preview-chats.png" alt="Chats" width="250">
  <img src="images/preview-profile.png" alt="Profile" width="250">
</p>

## Features

We make these features available without a membership:

### Grindr

- Unlimited profiles
- Full Viewed Me
- Read receipts
- Additional filters
- iOS widgets for recent chats and stats
- Right Now posts, including the purple Hosting emblem and a Hosting badge on profiles
- Albums that other profiles shared with you, with blurred previews for locked albums
- A Taken on Grindr watermark switch in the photo editor for new Grindr chat photos. The editor shows the just now mark inside the crop frame, so you can keep it in the photo
- Location spoofing

### Sniffies

- Read receipts and additional filters
- Link up to 7 Sniffies accounts at the same time, each with its own color for chats and grid logos
- Summon or terminate an anonymous profile
- Switch the sending account in a chat when more than one account is linked
- See who blocked you using the anonymous profile or any linked account that still has access
- Save profiles locally, including profiles later deleted or blocked
- Community chat: read posts with any account, send only when a linked account is Premium
- Location spoofing

### Photos and profiles

- Crop, flip or rotate a new photo before sending it
- Show all photos on a profile, plus photos the person sends in chat
- A photo sent by a photoless profile becomes that profile's photo
- Default silhouette for profiles without photos, with optional custom default photos from your gallery
- Per-account chat filter in the inbox

## Download and install

| Platform | Download | Version | Minimum OS |
| --- | --- | --- | --- |
| iPhone | [app.ipa](releases/app.ipa) | 0.4.0 | iOS 17.0 |
| Android | [app.apk](releases/app.apk) | 0.4.0 | Android 8.0 |


## Privacy and account risks

We store sign-ins on the device: in the iPhone Keychain on iOS and in app-private storage on Android. We also keep the AI keys you add on the phone. You can inspect the source and configuration yourself; open source alone is not a guarantee of security.

A lot of the important Grindr logic is all thanks to [Open Grind](https://git.opengrind.org/open-grind/open-grind), an open-source Grindr client. Thank you to its authors and contributors. Open Grind also has a read-only copy on [GitHub](https://github.com/open-grind/open-grind).

We have not had a ban while testing the Sniffies API, but that does not guarantee your account is safe. Unofficial clients may violate a service's terms and could result in account restrictions or a ban.

## Review the code

If you're unsure about installing an unofficial app, you can review the source yourself or use a coding assistant to help. An automated review can miss issues; check its findings and the code before deciding whether to install.

For example, [Freebuff](https://freebuff.com/docs/install) is a coding assistant you can use in a terminal. If you'd like to support us, here's our [Freebuff referral link](https://freebuff.com/?ref=ref-4cb1fdf8-7c7d-4227-8b35-01abd591e7d5&via=rewards_link) — bonus points if it helps us get a free MacBook Pro.

To use the CLI, install [Node.js](https://nodejs.org/) and Git, then run:

```bash
npm install -g freebuff
git clone https://github.com/mitchellorion/OpenGriffies.git
cd OpenGriffies
freebuff
```

Try this review prompt:

```text
Audit the iOS and Android app files in mitchellorion/OpenGriffies, along with related repository files, for malicious or risky code. Look for unfamiliar servers or hardcoded domains, exposed secrets or keys, obfuscated blobs, runtime code downloads, permissions, access to contacts, location, clipboard, microphone or camera, trackers or analytics, disabled TLS or ATS checks, JavaScript bridges in WebViews, shell commands and suspicious dependencies. For each verified finding, give the file and line, a code quote, what it does and its severity. Report only what you can verify, and distinguish expected behavior from actual risks.
```

To ask for help building, try:

```text
Help me review and build this repository for [Android/iOS]. Identify required dependencies, explain any risks you find, and walk me through building and installing the app. Don't remove or change code without explaining the change first.
```

## Build from source

We are the OpenGriffies team. We write the mobile apps in Swift for iPhone and Kotlin for Android.

- **iPhone:** Open `ios/CtrlAltOrion.xcodeproj` in Xcode. The `CtrlAltOrion` scheme builds the app and widgets.
- **Android:** Open `android/` in Android Studio, or run `./gradlew assembleStandardRelease` from that directory with JDK 17 and the Android SDK.
- **F-Droid flavor:** Run `./gradlew assembleFdroidRelease` from `android/`. This builds a separate app named **F*G** (`website.ctrlaltorion.opengriffies.fdroid`) that can be installed alongside the standard app. Its F-Droid metadata is in `fastlane/`.

## Repository layout

| Path | Contents |
| --- | --- |
| `ios/` | Swift app, Xcode project, widgets, assets and configuration |
| `android/` | Kotlin app, Gradle project, widgets, resources and manifest |
| `ai-worker/` | Worker for the optional AI auto-responder; we support LLM API keys here |
| `infra/` | AWS CloudFormation templates and Lambda handlers for accounts, AI replies, billing and chat |
| `scripts/` | Helper scripts for member plans |
| `docs/` | Platform pages, install guides and API notes |
| `releases/` | iPhone and Android builds |
| `images/` | App preview images |

## Donate

OpenGriffies is free. If it helps you, a tip helps cover build and hosting costs.

[PayPal](https://paypal.me/ctrlaltorionllc) · [Venmo](https://venmo.com/u/Mitchell-Beale-2)

- **Solana (SOL):** `AP2DvRBCtT39LpvWCxD6XYpqwoB7B5CXBtefScdpxhUx`
- **Ethereum (ETH):** `0x62a9d3981f34077e96a20abd60e42ff77d599128`

F-Droid users can also use the Donate link on the app page.

## License and credit

OpenGriffies is free software under the GNU General Public License v3.0. See [LICENSE](LICENSE). It is an unofficial client and is not affiliated with Sniffies or Grindr.

A lot of the important Grindr logic is all thanks to [Open Grind](https://git.opengrind.org/open-grind/open-grind) and its contributors.
