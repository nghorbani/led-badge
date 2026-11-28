# led-badge

Badge Studio is an Android app for writing jokes, emojis, pixel sprites and small animations to
an 11x44 LED name badge and sending them over a USB-C OTG cable. The repo also holds the Python
tools the app grew out of: a 5x9 pixel font, sprites, two party sets and a USB uploader for the
laptop.

Works with 11x44 USB LED name badges that show up as USB ID `0416:5020` (HID), such as the
Berrybase LED Name Tag. Bluetooth badges are not supported.

## Status

Work in progress. Version 0.1.1 is a USB test: it shows what the phone sees of the badge and sends
the bundled set A (eight banks) to it. The editor follows.

## Install

Open the [releases page](https://github.com/nghorbani/led-badge/releases) on the phone, download
`BadgeStudio-<version>.apk` and install it (Android asks once to allow installs from the browser).
Updates install over the previous version and keep your projects.

Every release APK is signed with the same key. To check a download, compare its certificate with
this SHA-256 fingerprint (subject `CN=nghorbani`):

```
bb8a4e5e83095fe41377f2ab181c61cd384a69df498495ea748ac0d8a31bcc3f
```

```powershell
& "$env:ANDROID_HOME\build-tools\37.0.0\apksigner.bat" verify --print-certs BadgeStudio-0.1.1.apk
```

## Using the USB test

1. Connect the badge to the phone with a USB-C OTG cable and switch the badge on.
2. Android offers to open Badge Studio. Tick "Always" so it opens without asking next time.
3. Tap "Send test set A". After the transfer, unplug the badge and press its small button until
   `M1-8` shows; it then loops through the eight banks.

The diagnostics card lists the phone model, Android version and the badge's USB interfaces and
endpoints. After each send, a second card shows the timeline: block timings (a run of good blocks
is one line with its fastest and slowest time), which block failed, when the badge dropped off
the bus, and the first bytes of up to ten replies from the badge. If sending fails, a screenshot
of both cards helps.

By default the app keeps a read queued on the badge's IN endpoint during a send: an asynchronous
USB request, queued before the first block and again after each reply. To write to the badge,
Android has to detach the system's HID driver, and without that driver nothing reads what the
badge sends back; on the first phone tested, the badge then restarted at block 3 of 109. Two
switches on the test screen change how the next send talks to the badge: "Read the badge's
replies" (on by default; a badge without an IN endpoint is sent to without it) and a 100 ms pause
before each block.

## Build

Needs JDK 17 or newer and the Android SDK with platform 37.2. In PowerShell:

```powershell
.\gradlew :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

`local.properties` (not in git) holds machine settings: `sdk.dir`, an optional `buildRoot` that
moves all build output out of the checkout, and an optional `signing.properties` pointing at a
file with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`. Without it the release
build is unsigned.

## Layout

- `core/`: plain Kotlin/JVM module with the badge protocol (no Android code); its tests run on
  the JVM.
- `app/`: the Android app (Jetpack Compose); `app/src/main/assets/diag/setA.bin` is the test
  buffer the USB test sends.
- `fixtures/golden/`: reference buffers (`badge.bin`) and bank bitmaps (`slotN.png`, one pixel
  per LED) for two complete 8-bank sets. Tests for both the Python tools and the app compare
  against them; header bytes 38..43 hold the build time and are ignored.

## Credits

The USB protocol notes follow the public reverse engineering in
[fossasia/led-name-badge-ls32](https://github.com/fossasia/led-name-badge-ls32) (GPL-2.0). No
code from that project is used here.

## License

Apache-2.0, see [LICENSE](LICENSE) and [NOTICE](NOTICE).
