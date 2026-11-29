# led-badge

Badge Studio is an Android app for writing jokes, emojis, pixel sprites and small animations to
an 11x44 LED name badge and sending them over a USB-C OTG cable. The repo also holds the Python
tools the app grew out of: a 5x9 pixel font, sprites, two party sets and a USB uploader for the
laptop.

Works with 11x44 USB LED name badges that show up as USB ID `0416:5020` (HID), such as the
Berrybase LED Name Tag. Bluetooth badges are not supported.

## Status

Work in progress. The app opens on the Studio: the badge's memory as eight bank rows with still
thumbnails. Tap a bank to open it with a large preview drawn as the badge's lights, type the
messages, add badge emojis from the bar above the keyboard, and send all eight banks over a USB-C
OTG cable. The Effects sheet sets a bank's effect, speed, blink and border, and a message's menu
gives that one message an effect of its own (it gets a bank of its own in its place). Arrange
moves, duplicates and clears banks and sets the brightness. "Draw" at the end of the emoji bar
opens a pixel editor for sprites of your own, which you then type as `:name:`. The Library, in the
Studio's menu, lists your sprites (edit or delete them), the badge emojis and the other built-in
sprites (copy one to edit it). Projects are saved as you type; Party A and Party B come in as
projects on the first start. The frame editor follows; the USB test is one tap away from the
Studio. Underneath, the Kotlin core lays out text with emojis and sprites, renders the banks and
encodes them; it reproduces both party sets byte for byte.

## Text on the badge

A message is plain text with `:name:` shortcodes for sprites, such as `PROST :mug:`. A shortcode
counts only when it names a sprite, so `TIME: 10:30` stays text. Letters (both cases), digits,
all ASCII punctuation, `äöüß`, `€`, `°` and the curly quotes phone keyboards type have pixel
glyphs. 70 phone emoji map to badge drawings (a beer to the mug, a flame to the fire); any
other character is drawn with the phone's own font and may look rough.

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
& "$env:ANDROID_HOME\build-tools\37.0.0\apksigner.bat" verify --print-certs BadgeStudio-0.1.4.apk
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
uv run python -m badge.preview sheet.png       # every glyph and sprite as LEDs, for a check by eye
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
and select the banks as the script prints). Results from the runs of 2026-11-28; the app's
constants are in `core/.../DeviceFacts.kt`, and a preview built on an estimate is labelled
approximate.

| Question | Calibration | Result |
|---|---|---|
| Empty banks (length 0) in the M1-8 loop: skipped, blank, or a stop? | `empty-banks` | The loop keeps running; an empty bank does not stop it. |
| Blink and border bits: which bank does bit 0 drive? | `blink-border` | Bit 0 drives bank 1. |
| Which 4 of the 48 columns of an animation frame are hidden? | `hidden-columns` | Open. The first run showed every edge marker, which a 44-column display cannot; to be repeated. The editors shade columns 0 to 3 and 44 to 47 until then. |
| Animation frames per second at speeds 1 to 8 | `hidden-columns` | Not timed yet: slow at speed 1, fast at 8. The app uses the reference driver's rates (1.2 to 15) and marks them approximate. |
| Scroll columns per second at speeds 1 to 8 | `scroll-speed` | Timed at 1, 3, 5 and 7: 5.2, 10.6, 19.3 and 45.7. Speed 8 is about 95, too fast to time well. 2, 4 and 6 are interpolated: 7.5, 14.3 and 29.7. |
| Laser, curtain, drop and still with content wider than the display | `wide-effects` | Works; what the extra columns do is not recorded yet. |
| Direction of scroll modes 1 to 3; what reveal modes do with 49 to 52 px | `modes` | Works as named; details not recorded yet. |
| How long M1-8 shows each bank; does it wait for a scroll line to finish? | `loop-timing` | Works; durations not recorded yet. |

## Layout

- `tools/`: the Python tools (see above); `tools/out/` holds local build output and is ignored.
- `core/`: plain Kotlin/JVM module (no Android code): the project model and its JSON, text
  layout (clusters, shortcodes, emoji), bank rendering, the encoder and header, the memory budget
  and the device facts. Its tests run on the JVM and compare presets A and B with the golden
  files. `core/src/main/resources/badge/` holds the exported font, sprites, emoji map and
  presets.
- `app/`: the Android app (Jetpack Compose). `usb/` sends a buffer to the badge; `data/` keeps
  projects as JSON files written atomically, with a debounced autosave; `send/` tracks the last
  complete send; `update/` reads the latest GitHub release once a day; `studio/` holds the
  editing rules of the Studio screen and `StudioModel`, the state behind it; `render/` draws
  characters the badge font lacks with the phone's font; `ui/` holds the Compose screens. The
  update check is the app's only network use: once a day it asks GitHub for this repository's
  latest release, which sends GitHub the phone's IP address and the app version, nothing else.
  `app/src/main/assets/diag/setA.bin` is the test buffer the USB test sends.
- `fixtures/golden/`: reference buffers (`badge.bin`) and bank bitmaps (`slotN.png`, one pixel
  per LED) for two complete 8-bank sets. Tests for both the Python tools and the app compare
  against them; header bytes 38..43 hold the build time and are ignored.
  `fixtures/header_vectors.json` holds headers from the Python encoder for every mode, speed,
  brightness, blink and border case; the core's header test checks against it.
- `DESIGN.md` and `design/`: the app's look (colours, type, shapes, motion) and the renders it
  was picked from.
- `third_party/fonts/`: the licences of the bundled fonts.

## Credits

The USB protocol notes follow the public reverse engineering in
[fossasia/led-name-badge-ls32](https://github.com/fossasia/led-name-badge-ls32) (GPL-2.0). No
code from that project is used here.

## License

Apache-2.0, see [LICENSE](LICENSE) and [NOTICE](NOTICE). The app bundles the Nunito and Fredoka
fonts under the SIL Open Font License 1.1 ([third_party/fonts/](third_party/fonts/)).
