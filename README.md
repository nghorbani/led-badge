# led-badge

Badge Studio is an Android app for writing jokes, emojis, pixel sprites and small animations to
an 11x44 LED name badge and sending them over a USB-C OTG cable. The repo also holds the Python
tools the app grew out of: a 5x9 pixel font, sprites, two party sets and a USB uploader for the
laptop.

Works with 11x44 USB LED name badges that show up as USB ID `0416:5020` (HID), such as the
Berrybase LED Name Tag. Bluetooth badges are not supported.

## Status

Work in progress. Version 0.1.3 is a USB test: it shows what the phone sees of the badge and sends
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
& "$env:ANDROID_HOME\build-tools\37.0.0\apksigner.bat" verify --print-certs BadgeStudio-0.1.3.apk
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

The app keeps a read queued on the badge's IN endpoint during every send: an asynchronous USB
request, queued before the first block and again after each reply. To write to the badge,
Android has to detach the system's HID driver, and without that driver nothing reads what the
badge sends back; on the first phone tested, the badge then restarted at block 3 of 109. With the
read, all blocks go through. A 100 ms pause before each block, as the reference Linux driver
makes, did not help and is not used.

## Build

Needs JDK 17 or newer and the Android SDK with platform 37.2. In PowerShell:

```powershell
.\gradlew :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

`local.properties` (not in git) holds machine settings: `sdk.dir`, an optional `buildRoot` that
moves all build output out of the checkout, and an optional `signing.properties` pointing at a
file with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`. Without it the release
build is unsigned.

## Python tools

`tools/` is a [uv](https://docs.astral.sh/uv/) project with the font, the sprites, the two party
sets, the laptop uploader and the export that feeds the app. In PowerShell, from `tools/`:

```powershell
uv run pytest                                  # header, golden buffers, export, calibration, release rules
uv run ruff check .
uv run python build.py all --no-gifs           # build both sets into tools/out and print the budget
uv run python upload.py A                      # write set A to the badge from the laptop (B works too)
uv run python export.py                        # rewrite the app's JSON assets after a font or sprite change
uv run python release.py --notes notes.md      # publish a release from a clean main (see the script's help)
```

`export.py` writes the font, the sprites, the emoji map and presets A and B to
`core/src/main/resources/badge/`, and the header test vectors to `fixtures/header_vectors.json`.
A test fails when a committed file differs from a fresh export. The presets store each joke as
editable text with `:sprite:` shortcodes; the tests rebuild every bank of both sets from them and
compare with the golden bitmaps.

## Device facts

Some of the badge's behaviour is not documented. Each row below is settled by one calibration
buffer sent from the laptop (`uv run python upload.py --calibrate <name>`, then unplug the badge
and select the banks as the script prints). Until a row is measured, the app labels the related
preview as approximate.

| Question | Calibration | Result |
|---|---|---|
| Empty banks (length 0) in the M1-8 loop: skipped, blank, or a stop? | `empty-banks` | not measured yet |
| Blink and border bits: which bank does bit 0 drive? | `blink-border` | not measured yet |
| Which 4 of the 48 columns of an animation frame are hidden? | `hidden-columns` | not measured yet |
| Animation frames per second at speeds 1 to 8 | `hidden-columns` | not measured yet |
| Scroll columns per second at speeds 1 to 8 | `scroll-speed` | not measured yet |
| Laser, curtain, drop and still with content wider than the display | `wide-effects` | not measured yet |
| Direction of scroll modes 1 to 3; what reveal modes do with 49 to 52 px | `modes` | not measured yet |
| How long M1-8 shows each bank; does it wait for a scroll line to finish? | `loop-timing` | not measured yet |

## Layout

- `tools/`: the Python tools (see above); `tools/out/` holds local build output and is ignored.
- `core/`: plain Kotlin/JVM module with the badge protocol (no Android code); its tests run on
  the JVM. `core/src/main/resources/badge/` holds the exported font, sprites, emoji map and
  presets.
- `app/`: the Android app (Jetpack Compose); `app/src/main/assets/diag/setA.bin` is the test
  buffer the USB test sends.
- `fixtures/golden/`: reference buffers (`badge.bin`) and bank bitmaps (`slotN.png`, one pixel
  per LED) for two complete 8-bank sets. Tests for both the Python tools and the app compare
  against them; header bytes 38..43 hold the build time and are ignored.
  `fixtures/header_vectors.json` holds headers from the Python encoder for every mode, speed,
  brightness, blink and border case; the app's header encoder will be tested against it.

## Credits

The USB protocol notes follow the public reverse engineering in
[fossasia/led-name-badge-ls32](https://github.com/fossasia/led-name-badge-ls32) (GPL-2.0). No
code from that project is used here.

## License

Apache-2.0, see [LICENSE](LICENSE) and [NOTICE](NOTICE).
