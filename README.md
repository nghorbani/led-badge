# led-badge

Badge Studio is an Android app for writing jokes, emojis, pixel sprites and small animations to
an 11x44 LED name badge and sending them over a USB-C OTG cable. The repo also holds the Python
tools the app grew out of: a 5x9 pixel font, sprites, two party sets and a USB uploader for the
laptop.

Works with 11x44 USB LED name badges that show up as USB ID `0416:5020` (HID), such as the
Berrybase LED Name Tag. Bluetooth badges are not supported.

## Status

Work in progress. The first milestone is sending a prepared buffer from the phone to the badge.

## Layout

- `fixtures/golden/`: reference buffers (`badge.bin`) and bank bitmaps (`slotN.png`, one pixel
  per LED) for two complete 8-bank sets. Tests for both the Python tools and the app compare
  against them; header bytes 38..43 hold the build time and are ignored.

## Credits

The USB protocol notes follow the public reverse engineering in
[fossasia/led-name-badge-ls32](https://github.com/fossasia/led-name-badge-ls32) (GPL-2.0). No
code from that project is used here.

## License

Apache-2.0, see [LICENSE](LICENSE) and [NOTICE](NOTICE).
