<p align="center"><img src="docs/logo.png" width="140" alt="BORK logo"></p>

<h1 align="center">BORK Station</h1>

<p align="center"><b>BORK - Bored at Work.</b><br>Use your phone as a console at work. Similar to Samsung DeX, but optimized for gaming.</p>

Plug your Android phone into a monitor, pick a game, and play it full screen at the monitor's own resolution and refresh rate. Your phone becomes the gamepad.

![A phone used as a gamepad, with its game extended to a monitor](docs/hero.svg)

**[Download BORK.apk](https://github.com/StarkonAbin/BORK-Station/releases/latest/download/BORK.apk)** (Android 12 or newer)

## Features

### A console home screen on your monitor
No desktop, no taskbar, no menus. Just your games, picked with a gamepad.

![BORK's game selector on the monitor](docs/monitor.png)

### Everything else stays on the phone
Tap an app to play it on the monitor. Hold it to add it to your game library or pin it to the front.

![BORK's home on the phone, with the game library](docs/home.png)

### Your phone is the gamepad
Two sticks, D-pad, triggers, bumpers, L3/R3, and a touchpad for games that need a pointer. The keyboard button opens Android's keyboard, so you can type on the monitor.

![The on-screen gamepad](docs/gamepad.png)

### Make the gamepad yours
Drag any section to move it. Drag its yellow dot to resize it.

![The gamepad editor](docs/editor.png)

### Choose resolution and refresh rate
BORK lists what your monitor offers and holds your choice while you play.

![The refresh rate list, from 50 to 200 Hz](docs/rates.png)

It also warns you before a setting that can heat up the phone.

![The overheating warning](docs/warning.png)

### Performance Monitor
FPS, 1% lows, CPU, GPU, temperatures and RAM, live on the phone while you play. You can also show an FPS counter on the monitor, on the left, in the middle or on the right.

![The Performance Monitor](docs/performance.png)

## What you need

- Android 12 or newer
- A phone or tablet that supports **video output over USB-C**. Many cheaper phones don't.
- A USB-C to HDMI adapter and a monitor
- Wi-Fi, to start BORK's helper

## Tested on

| Device | How |
| --- | --- |
| vivo I2501, Android 17 | Real monitor, up to 1080p at 200 Hz |
| Lenovo Legion Tab TB321FU, Android 16 | Real monitor. The resolution has to be set in Lenovo's own settings. |
| Plain Android 12, 14 and 16 | Google's emulator with a simulated second screen |

Other brands haven't been tried with a real monitor yet. If you try one, please open an issue and say how it went.

On Android 12 and 13, some games may ignore the on-screen gamepad, because Android doesn't present it as a real controller there.

## Install

1. On your phone, [download BORK.apk](https://github.com/StarkonAbin/BORK-Station/releases/latest/download/BORK.apk) and open it.
2. If Android asks, allow your browser to install apps. It may warn you because BORK isn't from the Play Store.
3. Continue with [First start](#first-start).

## Build it yourself

You need a JDK (17 or newer) and the Android SDK with a platform, build tools and adb.

```bash
./build.sh
```

This runs the tests and creates `BORK.apk`. With USB debugging on and the phone connected:

```bash
adb install -r BORK.apk
```

## First start

1. Open BORK on the phone. When it asks, allow it to display over other apps.
2. Connect to Wi-Fi. In Developer options, turn on **Wireless debugging** and tap its name to open it.
3. Tap **Pair device with pairing code** and leave the code on screen.
4. Pull down the notifications and type the code into BORK's.
5. Plug in the monitor and tap **Take over**.

You only pair once. After a phone restart, the helper has to start again, which needs Wi-Fi and Wireless debugging.

If you'd rather not pair, connect the phone to a computer with USB debugging and run `./start-helper.sh`.

## Why it needs a helper

Android doesn't let normal apps put other apps on an external display, or control them there. BORK's helper runs with the same access as a computer with USB debugging, which does allow it. Pairing gives BORK that access, so only do it if you trust the build you installed. BORK's only network connection is to the phone's own Wireless debugging, on the phone itself.

## Font credits

BORK's look owes a lot to two free pixel fonts. Thank you to the people who made them!

| Font | Made by | Used for | Licence |
| --- | --- | --- | --- |
| [Raster Forge](https://ggbot.itch.io/raster-forge-font) | [GGBotNet](https://www.ggbot.net) | Titles, big numbers, gamepad and home buttons | [CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/) |
| [Not Jam Mono Clean](https://not-jam.itch.io/not-jam-mono-clean-13) (16 px) | [Not Jam](https://not-jam.itch.io) | All other text | [CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/) |

## Trademarks

Game names, icons and artwork in the screenshots belong to their owners. BORK is not affiliated with them, or with Samsung.
