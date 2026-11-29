# Badge Studio design

The app ships one look, **warm**: tangerine on cream by day, on warm charcoal at night, with
Nunito for all text and generous rounded corners. The LED panel is the one dark surface in the
light theme; it stays near black in both themes so the lights look the way the badge shows them.

The values live in `app/src/main/kotlin/io/github/nghorbani/ledbadge/ui/theme/Theme.kt`
(`Look.WARM`, `PICKED`). Light or dark follows the system.

## How the look was picked

The Studio screen was rendered in three looks, each light and dark, on the project's emulator
(API 36, 420 dpi, 1080 x 2400) with preset Party A, a connected badge and the update row showing.
The renders are in `design/looks/`:

| Look | Light | Dark |
|---|---|---|
| Wallpaper: Material 3 with the phone's wallpaper colours | `wallpaper-light.png` | `wallpaper-dark.png` |
| **Warm** (picked): tangerine, cream, Nunito, rounder corners | `warm-light.png` | `warm-dark.png` |
| Playful: violet with pink and sunflower, Fredoka headings | `playful-light.png` | `playful-dark.png` |

`warm-text200.png` shows the picked look at 200 % font size and `warm-360dp.png` on a 360 dp
wide phone. The rejected looks stay in `Theme.kt` so the renders can be made again; they cost
the app the Fredoka font (about 155 KB) and two unused colour sets.

`design/layouts/` holds the three ways that were rendered to show the eight memory banks and
their messages: bank tabs, a **memory list** (picked and built) and a memory map. The memory list
shows every bank as a row with a still thumbnail; the open bank unfolds in place with the moving
preview, its messages and the Effects button.

To render again (headless emulator running, Git Bash):

```
./gradlew :app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=io.github.nghorbani.ledbadge.ui.StudioLooksCapture \
  -Pandroid.testInstrumentationRunnerArguments.looks=1 \
  -Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true
MSYS_NO_PATHCONV=1 adb pull /sdcard/Android/data/io.github.nghorbani.ledbadge/files/looks design/
```

Without `leaveApksInstalledAfterRun` the test run uninstalls the app and its files with it.

## Messages and effects

The badge plays one effect, speed, blink and border per bank, so every message in a bank plays
with that bank's effect. Each message's menu has "Effects": for a message that shares its bank,
the message moves into a bank of its own in the place it plays (the messages after it follow in
a bank with the old effect), using empty banks for room. A message alone in its bank, or the one
a Still, Drop, Curtain or Laser bank shows, opens the bank's own Effects sheet.

## Own sprites

"Draw" at the end of the emoji bar opens the pixel editor: the sprite's lights on the dark panel,
one cell per light, at least 24 dp each. Draw and Move are separate modes, so one finger either
paints or pans and never both; two fingers zoom in either mode and take back a stroke they cut
into. A stroke that starts on a lit cell darkens, and a fast stroke fills the cells between two
touches. The tools are words (Left, Mirror, Wider and so on), the same buttons as elsewhere, with
Undo and Redo first. Clear, and leaving with changes, ask first. The name is the shortcode; it is
typed in small letters with `_` for spaces and says what is wrong as you type. A saved sprite
joins the emoji bar after the built-in ones and works as `:name:` at once. While a save runs, Save
reads "Saving" and the grid and tools hold still, so the sprite saved is the one on screen. A finger
drawing on the grid hides the light under it, so a magnified readout of the 5 x 5 cells around it
sits just above the finger (below it near the top edge) until the finger lifts. On a screen wider
than tall (landscape, 600 dp and up) the tools and the name sit in a 280 dp rail beside the grid.

The Library (Studio menu) lists your own sprites first, then the badge emojis (each with the phone
emoji that turns into it) and the other built-ins, each row with its lights and its shortcode and
the actions under them. An own sprite opens in the editor with its name fixed, and Copy gives it
another name; a built-in is copied first, under the first free `name_2`, `name_3`. Delete asks
first and says how many projects use the sprite (the open project as it is on screen); its
shortcodes then show as plain text with the unknown-shortcode hint. A count or a delete that fails
says so. With no own sprites the section says "No sprites of your own yet" with "Draw one".

## Colour roles

| Role | Light | Dark | Used for |
|---|---|---|---|
| Canvas (background, surface) | `#FFF7F0` | `#1B1512` | screen, window background |
| Surface raised (surface containers) | `#FFF0E5` to `#F1DCCB` | `#231C18` to `#3E342D` | send bar, emoji bar, sheets, cards |
| Accent (primary) | `#D9542B` | `#FF9A70` | Send button, selection, links, launcher icon background |
| On accent | `#FFFFFF` | `#4A1500` | text on the Send button |
| Selection (primary container) | `#FFDBCC` | `#7A2E10` | the open bank chip |
| Secondary (amber) | `#9A6514` | `#F0BC6A` | the update row |
| Tertiary (teal) | `#2E7D6B` | `#8ED6C2` | the first-start tip |
| Error | `#BA1A1A` | `#FFB4AB` | save failure, unknown shortcodes |
| Text | `#2A1F19` | `#F2E6DD` | body text |
| Secondary text | `#6A5548` | `#D8C3B5` | details, hints; tinted from the surface, never plain grey |

LED roles do not follow the theme:

| Role | Value |
|---|---|
| Panel | `#111111` |
| LED on | `#FF2D19` (`rgb(255, 45, 25)`, as `tools/badge/preview.py` draws it) |
| LED off | one seventh of LED on, `#240603` |
| Badge case in drawings | `#1A1512` |

## Type

Nunito (variable, OFL, `app/src/main/res/font/nunito.ttf`, licence in `third_party/fonts/`) for
every role, so the app does not depend on the phone's font:

| Role | Weight |
|---|---|
| Display, headline, large title (project name, sheet titles) | 800 |
| Medium and small titles | 700 |
| Body (16 sp and up for message text) | 400 |
| Labels (buttons, chips) | 700 large, 600 medium and small |

## Shapes

Corner radii: extra small 8 dp, small 12 dp, medium 20 dp, large 28 dp, extra large 32 dp. The
LED panel has its own 16 dp radius. Tonal surfaces and spacing group content; there are no
decorative shadows.

## Motion

- One authored moment: after a send, the bar of lights is full, the badge drawing rises in
  (300 ms, ease out) with its button lit, and the phone gives one confirm tick.
- Sheets use the Material defaults (200 to 250 ms).
- Only the open bank's large preview moves, at the bank's rate. It has a pause button, and a
  pause holds when another bank opens; with "Remove animations" on, it starts paused, showing
  the start of the bank.
- Nothing else moves.

## Launcher icon

An adaptive icon: the badge's dark panel with a heart of lit lights on the accent colour, plus a
monochrome layer for themed icons (`res/drawable/ic_launcher_foreground.xml`,
`ic_launcher_monochrome.xml`, `res/mipmap-anydpi/ic_launcher.xml`).

## Accessibility

- Touch targets are at least 48 dp; the Send button is 56 dp high and full width.
- TalkBack reads the preview as "Badge preview, bank 1, Scroll left: DANCE LIKE NOBODY'S FILMING
  dance up, ..." (shortcodes as their names), bank chips as "Bank 3, ..." with the first message,
  badge emojis by name, and the send bar and send sheet as live regions.
- Warnings carry text, never colour alone. A character the phone font draws is underlined and
  named under its field ("The phone font draws ...; it may look rough.") with "Pick a badge emoji
  instead"; an unknown `:name:` is underlined and named ("No sprite called :name:").
- Text up to 200 % wraps without clipping; the content is at most 600 dp wide on large screens.
