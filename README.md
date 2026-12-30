<p align="center"><img src="docs/logo.png" width="140" alt="BORK logo"></p>

<h1 align="center">BORK Station</h1>

<p align="center"><b>BORK - Bored at Work.</b></p>

<p align="center">Use your phone as a console at work. Similar to DeX, but stripped down and optimized for gaming.<br>Simply connect your phone to a monitor, and game away!<br>Depending on your device, also supports high refresh rate output.</p>

![A phone used as a gamepad, with its game extended to a monitor](docs/hero.svg)

<p align="center"><b><a href="https://github.com/StarkonAbin/BORK-Station/releases/latest/download/BORK.apk">Download BORK.apk</a></b> · <a href="#minimum-requirements">Minimum requirements</a> · <a href="#first-start">First start</a></p>

## Console Home Screen at Work, or Anywhere Really...

Lunch break. There's a perfectly good monitor on your desk, and a perfectly good console in your pocket.

A simple yet sleek home for all your games. No complicated personalization or setup: just plug it in, set up debugging once, and enjoy your games on the big screen.

- Full-screen games, with no desktop, taskbar or windows in the way
- Browse and launch everything with a gamepad
- Wi-Fi and battery always in sight

![BORK's game selector on the monitor](docs/monitor.png)

## Your Library, Your Rules

Got 200 apps but only play five? Your monitor only needs to know about the five.

Tap any app on your phone to send it to the monitor. Hold it to add it to your library, or pin your current obsession to the front. All the settings stay on the phone, so the big screen is just for games.

![BORK's home on the phone, with the game library](docs/home.png)

## Your Phone as the Gamepad

Forgot your gamepad at home? Don't worry, we got you! Gamepad, touchpad and keyboard, all in one place.

- **Gamepad:** two sticks, D-pad, ABXY, bumpers, triggers, L3/R3, and - / +
- **Touchpad:** for games and menus that expect a finger
- **Keyboard:** type on the monitor with your phone's own keyboard, for logins and chat

![The on-screen gamepad](docs/gamepad.png)

## Gamepad Customization

Big thumbs? Small phone? Strong opinions about where the D-pad goes?

It's customizable too! Simply drag to move, and pull the yellow dot to resize. Changed your mind? Reset brings the original layout back.

![The gamepad editor](docs/editor.png)

## Performance Monitor

Brought your controller with you? Use your phone as the performance monitor dock!

- **FPS and 1% lows,** with a graph of the last minute
- **CPU and GPU** clock speed, load and temperature
- **Battery** level and temperature
- **RAM** usage
- **Simple view,** for when you only want the essentials
- **FPS counter on the monitor,** on the left, in the middle or on the right

What you see depends on what your phone lets BORK read.

![The Performance Monitor](docs/performance.png)

## High Refresh Rate Output

That office monitor might be faster than anyone at work realizes.

Pick the resolution and refresh rate your monitor offers, and BORK holds them while you play. We've had it running at 1080p and 200 Hz. How high you can go depends on your phone, adapter, monitor and game, and some devices only let you change it in their own settings.

![The refresh rate list, from 50 to 200 Hz](docs/rates.png)

## Keeps Its Cool, or at Least Warns You

Pushing pixels makes phones hot. Before you pick a demanding resolution or refresh rate, BORK tells you what you're getting into. Got a phone cooler? This is its moment.

![The overheating warning](docs/warning.png)

## Minimum Requirements

| | Minimum | Recommended |
| --- | --- | --- |
| **System** | Android 12 | Android 14 or newer, for the best gamepad support |
| **Phone or tablet** | USB-C port with **DisplayPort Alt Mode** (video output) | One that can output more than 60 Hz |
| **Connection** | USB-C to HDMI adapter, or a USB-C cable that carries video | Adapter and cable rated for your resolution and refresh rate, such as 1080p at 120 Hz |
| **Monitor** | Any monitor or TV with HDMI, or with USB-C video input | A high refresh rate monitor |
| **Setup** | Developer options with Wireless debugging, and Wi-Fi to start BORK | Same as minimum |
| **Controller** | None, your phone is one | Any Android-compatible controller, if you like real buttons |

**Not sure your phone has video output?** Look up its specs for "DisplayPort", "DP Alt Mode" or "video output" over USB-C. A USB-C port alone isn't enough: phones with USB 2.0 ports usually can't do it. If plugging in a monitor already mirrors your screen, you're good to go.

**A power tip:** an adapter with a USB-C charging port lets you charge while you play.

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
