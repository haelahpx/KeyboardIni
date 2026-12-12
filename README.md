<p align="center">
  <img src="docs/keyboardini.svg" width="96" height="96" alt="KeyboardIni Logo" />
</p>

<h1 align="center">KeyboardIni</h1>

<p align="center">
  <strong>Ultra-lightweight (~991 KB) native Android Bluetooth HID Mouse, Keyboard, Media Remote, Slides Presenter &amp; Gamepad — zero desktop software required.</strong>
</p>

<p align="center">
  <img src="https://img.shields.io/github/actions/workflow/status/haelahpx/KeyboardIni/ci.yml?style=flat-square&label=CI" alt="CI" />
  <img src="https://img.shields.io/badge/Kotlin-Native%20Android-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin" />
  <img src="https://img.shields.io/badge/APK-~991%20KB-30D158?style=flat-square" alt="APK Size" />
  <img src="https://img.shields.io/badge/Bluetooth%20HID-Zero%20PC%20App-0A84FF?style=flat-square&logo=bluetooth&logoColor=white" alt="Bluetooth HID" />
  <img src="https://img.shields.io/badge/Works%20On-Linux%20%7C%20Windows%20%7C%20macOS-FCC624?style=flat-square" alt="Platforms" />
  <img src="https://img.shields.io/badge/License-MIT-0A84FF?style=flat-square" alt="MIT License" />
</p>

<p align="center">
  <a href="https://haelahpx.github.io/KeyboardIni/"><strong>Website &amp; Showcase</strong></a> ·
  <a href="https://github.com/haelahpx/KeyboardIni/releases/latest/download/KeyboardIni-v1.0.0.apk"><strong>Download APK</strong></a> ·
  <a href="#quick-start">Quick Start</a> ·
  <a href="#build-from-source">Build from Source</a>
</p>

---

## Overview

**KeyboardIni** turns your Android phone (Android 9+) into a standard wireless **Bluetooth HID Mouse & Keyboard** for **Linux, Windows, macOS, Steam Deck, and Android TV**.

Because it uses Android's built-in `BluetoothHidDevice` API, **nothing needs to be installed on your computer** — your desktop sees your phone as a regular physical Bluetooth keyboard and mouse. Written in pure native Kotlin with zero Compose/Flutter/Material bloat, **zero Internet permission**, and a **~991 KB** release APK.

## Key Features

- **Zero Desktop Software:** Works out of the box on **Linux**, **Windows**, **macOS**, and any OS that supports standard Bluetooth keyboards & mice.
- **Privacy First & Offline:** Does **not** request `INTERNET` permission. All input goes directly over Bluetooth HID to your paired computer.
- **Precision Touchpad + Gestures:**
  - 1-finger move with sub-pixel precision & flick acceleration
  - 1-finger tap = Left Click, double-tap & drag = Click-and-Drag
  - 2-finger tap = Right Click, 2-finger drag = Vertical & Horizontal Scroll
  - Pinch-to-Zoom (`Ctrl + Scroll`) & 3-finger workspace gestures
  - Right-edge vertical scroll strip + Left-handed mode
  - **Air Mouse** mode using your phone's gyroscope
- **Native Keyboard & Quick Key Bar:**
  - Type seamlessly using your phone's native keyboard (Gboard, SwiftKey, etc.)
  - Sticky modifiers (`Ctrl`, `Alt`, `Super/Cmd`) + quick keys (`Esc`, `Tab`, Arrows, `Del`, `Home`, `End`, `PgUp`, `PgDn`, `Mid`, `F1`–`F12`)
  - One-tap **Paste Phone Clipboard to PC**
- **5 Built-In Modes:**
  - **Touchpad** (Mouse + Keyboard + Air Mouse)
  - **Media Remote** (Play/Pause, Next/Prev, Volume, Brightness)
  - **Slides Presenter** (Start F5, Next/Prev Slide, Blank Screen, Esc + Volume Key navigation)
  - **Shortcuts** (Copy, Paste, Cut, Select All, Undo, Redo, Alt+Tab, Overview, Desktop switching, Screenshot, Lock PC)
  - **Gamepad** (PlayStation & Xbox layouts, Default/FPS/Racing presets, customizable button positions/sizes/keybinds, Fullscreen Landscape, and Gyro Aim/ADS/Steer)
- **Auto-Reconnect:** Remembers your last paired computer and reconnects automatically when you open the app.

## Quick Start

1. **Download & install** the latest APK from [GitHub Releases](https://github.com/haelahpx/KeyboardIni/releases/latest) (or click **Download APK** on the [showcase site](https://haelahpx.github.io/KeyboardIni/)).
2. **Pair your phone** with your Linux, Windows, or macOS computer in **Bluetooth Settings**.
3. Open **KeyboardIni** → tap the top status bar → tap your paired computer.
4. Done — your phone now controls your desktop wirelessly with zero desktop software!

## Build from Source

Requires JDK 17+ and Android SDK (API 35).

```bash
git clone https://github.com/haelahpx/KeyboardIni.git
cd KeyboardIni/android
./gradlew assembleRelease
```

The release APK will be output to:
`android/app/build/outputs/apk/release/app-release.apk`

Install to a connected phone via ADB:
```bash
adb install -r android/app/build/outputs/apk/release/app-release.apk
```

## Permissions

KeyboardIni only requests Bluetooth permissions required for `BluetoothHidDevice`:
- `BLUETOOTH_CONNECT`, `BLUETOOTH_SCAN` (`neverForLocation`), `BLUETOOTH_ADVERTISE` (Android 12+)
- `BLUETOOTH`, `BLUETOOTH_ADMIN` (Android 9–11)
- **No Internet, Location, Storage, or Camera permissions.**

## License

Released under the [MIT License](LICENSE).
