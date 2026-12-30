# Changelog

All notable changes to Pillion are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/), and the project aims for
[Semantic Versioning](https://semver.org/).

## [Unreleased]

## [0.6.7-tracer7] - 2026-12-30

### Fixed
- Bike screens: a real 2026 Tracer 7 GT dials the phone and then says nothing. The app now asks it for its ID and
  code (message 0x0139, answered by 0x013A), on the classic link and, failing that, over Bluetooth LE.
- When Yamaha's app is already accepted on the same phone, Synodos shares that connection at once.

## [0.6.6-tracer7] - 2026-12-29

### Changed
- Bike screens: the app no longer dials the bike or tries its address blindly while waiting. Both could get in the
  way at the moment the bike calls the phone.
- With the screen on, the search looks at every announcement instead of relying on the phone's name filter.
- The phone's temperature state is also sent as its own message, as a known working client does.

### Added
- "Copy diagnosis": where the connection stops, ready to paste. It holds no bike ID, code, names or messages.
- A separate step shows whether the bike called the phone. Screenshots of the page are allowed, except while a code is typed.

## [0.6.5-tracer7] - 2026-12-28

### Changed
- Same app as 0.6.4, published again from the cleaned-up history.

## [0.6.4-tracer7] - 2026-12-27

### Changed
- The creator of Synodos is shown as vpapaion.

## [0.6.3-tracer7] - 2026-12-27

### Changed
- All permissions are asked for on one page, shown at first launch, with one button that goes through them all.
  The other screens no longer ask; they lead to that page only when something they need is missing.
- Refusing notifications no longer stops the dash from starting.
- Creators are listed in About, on the welcome page and in the README: vpapaion (Synodos),
  Alexandre Vega (Pillion) and C0Newb (YammiC).

## [0.6.2-tracer7] - 2026-12-27

### Fixed
- **Bike screens could not connect.** The control unit dials the phone over classic Bluetooth first, sends its ID
  and code there, and only then accepts the Bluetooth LE link. The app never listened for it. It now does, so no
  code has to be found or typed. Order and tolerance of the later steps follow what
  [YammiC](https://github.com/C0Newb/YammiC) documents for a real unit (written anew, no code copied).
- Searching keeps working with the phone's screen off.

### Added
- The setup screen shows each connection step and why the last attempt ended, and can share the log.
- The bike shows a short "Phone connected" message when the link is up.

## [0.6.1-tracer7] - 2026-12-27

### Changed
- Bike screens connect through the existing Bluetooth pairing, as 2025 models with "Discovery Mode" expect.
  The ID and 6-character code are only for models with a printed QR code. The log records which services and
  message numbers the bike uses, never their contents.

## [0.6.0-tracer7] - 2026-12-27

### Added
- **Bike screens.** Calls, messages, music with handlebar buttons, weather, clock and phone status on the
  motorcycle's own screens over Bluetooth LE, without the Yamaha app. Needs the bike's ID and 6-character code
  (QR scan or typing). An independent implementation of the message layouts documented by the
  [YammiC](https://github.com/C0Newb/YammiC) project; no code was copied (GPLv3 and this project's
  PolyForm Noncommercial license cannot be combined).

### Changed
- The app is now called **Synodos** (based on Pillion) and has its own icon. Android's labels are Greek by default.
- New home screen: choose app or map, one Start button, a list of the settings still missing.
- Shorter explanations in Settings. The safety notice is shown until accepted, not at every start.

## [0.5.0-tracer7] - 2026-12-26

### Added
- **Black screen.** Covers the phone instead of locking it, so a shared app stays on the dash. Needs
  Android 14+ and "A single app" sharing. Hold the screen to return.
- Waiting-for-the-bike state, Stop button in the notification.

### Fixed
- Sharing is asked for again at every unlock and on opening Pillion, not once on the lock screen.
- Plain mirroring recovers after a lock too; it used to freeze on the last picture.
- A still screen no longer looks like a paused capture after sharing again.
- A link that stops answering, or a blocked write, is reopened after 10 s (idea: HikeAndMap/pillion).
- Every mode waits for the bike; "not paired" and "Bluetooth off" are still reported at once.
- The CPU wake lock lasts 16 h (was 3 h); the screen timeout no longer locks the phone while sharing.
- If the dedicated-display helper cannot start, the GPS map is shown instead of ending the session.
- Wake a sleeping phone before creating the dedicated display (alexandrevega/pillion#27, @waiasu).

## [0.2.0-alpha] - 2026-06-28

Second alpha. iOS joins Android, and a SOLID head-unit architecture lands so the app can drive more than
one dash type — including **SDL over USB** (full-motion H.264) alongside the original NaviLite slideshow.

### Added
- **iOS app** (Kotlin Multiplatform + SwiftUI shell). NaviLite mirroring over the MFi External Accessory
  session, captured via a ReplayKit broadcast upload extension; TCP fallback to the dev emulator.
- **Bike / app onboarding.** First launch (and a "Change" action in Settings) lets you pick the head unit;
  the choice is persisted per platform and the shared UI resolves the right session for it.
- **SDL "Path B" — USB full-motion video** to SDL head units, registering under the Garmin *Motorize*
  identity (NAVIGATION, high bandwidth):
  - Android: AOA transport via the SDL router service + `MediaProjection` mirror, auto-streaming on the
    dash's `FULL` HMI state with a graceful screen-off stop so the bike doesn't hang.
  - iOS: `SDLManager` + CarWindow projection via `sdl_ios` (SPM), declaring the iAP2 EAP protocols and
    `external-accessory` background mode. Renders the app's own dash content (not a phone mirror).
- **Open head-unit model (SOLID).** `HeadUnitProfile` / `HeadUnitRegistry` / `SessionFactory`, an extensible
  `LinkKind`, and a `VideoPreference` (JPEG slideshow vs negotiated H.264) — new bikes/transports plug in
  without touching existing code. See `docs/ARCHITECTURE_HEADUNITS.md` and `docs/SDL_INTEGRATION.md`.
- **Per-platform versioning** + in-app update check sourcing each build's own version.
- Android: self-healing dedicated dash via loopback ADB (survives Wi-Fi loss) and locked-screen dash
  rendering on Android 16.
- **Unit tests + code coverage** (Kover): protocol codec/CRC, captured echo-auth vectors, frame-reader
  resync, the full NaviLite handshake sequence, and the head-unit registry/profiles/identity.

### Known limitations
- iOS SDL/USB connection to a physical head unit is pending on-bike verification (the build is complete and
  ad-hoc/placeholder-signed; no Apple Developer certificate is used).
- SDL/USB requires a USB-capable head unit; Bluetooth-only bikes (e.g. MT-07) use the NaviLite path.

## [0.1.0-alpha] - 2026-06-12

First alpha. Android-only; the shared protocol/engine is ready for an iOS target later.

### Added
- Mirror the phone screen to a Garmin-powered Yamaha dash over Bluetooth (NaviLite), ~480×240.
- NaviLite protocol implementation: framing, CRC-32/MPEG-2, and the universal echo-auth (no per-bike
  key). Unit-tested against captured frames.
- `MirrorEngine` with platform-agnostic `ByteChannel` / `ScreenSource` abstractions.
- Android: RFCOMM transport, MediaProjection screen capture, foreground service with a wake lock.
- Compose UI (light/dark): connect guide, live FPS, Start/Stop, and a Settings screen with
  **Battery & quality** controls (JPEG quality + frame-rate cap).
- Launch-time experimental-safety disclaimer.
- In-app update check against GitHub Releases.
- Adaptive launcher icon.

### Known limitations
- Field-testing is limited to a single MT-07 (2025); other bikes are untested — reports welcome.
- The phone must be mounted in landscape (auto-rotate on) for the map to fill the dash.
- No iOS build yet.

[Unreleased]: https://github.com/alexandrevega/pillion/compare/v0.2.0-alpha...HEAD
[0.2.0-alpha]: https://github.com/alexandrevega/pillion/compare/v0.1.0-alpha...v0.2.0-alpha
[0.1.0-alpha]: https://github.com/alexandrevega/pillion/releases/tag/v0.1.0-alpha
