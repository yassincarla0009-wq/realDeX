# realDeX

**A DeX-style desktop for any Android phone, on your TV, over Screen Cast.** No Samsung phone, no cable, no root.

Cast your phone to a TV the normal way (Miracast / Screen Cast), open realDeX, and the TV becomes a desktop: a taskbar, a Start menu, apps in floating windows with rounded corners, a Control Centre for the phone, all in your phone's Material You colors. Your phone keeps its own screen.

![realDeX desktop on a TV](docs/desktop.png)

## Screenshots

**Floating windows** with rounded corners, open apps on the taskbar (dots), and the tray clock:

![Floating windows](docs/windows.png)

| Start menu (search, drag apps to the desktop) | Control Centre (really controls the phone) |
|---|---|
| ![Start menu](docs/start-menu.png) | ![Control Centre](docs/control-centre.png) |

| Right-click the desktop | The phone app: Setup and Settings |
|---|---|
| ![Right-click menu](docs/right-click-menu.png) | <img src="docs/phone-setup.png" width="49%"> <img src="docs/phone-settings.png" width="49%"> |

## What you get

- **Desktop on the TV**: live wallpaper in your Material You colors, clock with a greeting, desktop app icons (drag apps onto it from the Start menu), an "At a glance" card (battery, Wi-Fi, next alarm, music).
- **Taskbar**: Start, pinned apps, open apps with indicators, and a tray (Wi-Fi, battery, time) that opens the **Control Centre**.
- **Floating windows**: apps open as desktop-sized windows with rounded corners, with open / minimize / maximize / close animations, and a bar to restore or close maximized apps.
- **Control Centre**: brightness, volume, Wi-Fi, Bluetooth, mobile data, airplane mode, Do Not Disturb, flashlight, battery saver, location, dark theme, auto-rotate, media controls, TV screenshots.
- **Material You**: follows your phone's wallpaper colors; themed icons like your home screen.
- **Mouse and keyboard on the TV**: plug them into the phone (USB-C / Bluetooth), or use your **Windows laptop's** keyboard and mouse with **realDeX Remote** (press **Win+0** to switch).
- **Win key**: on a keyboard (plugged in or via realDeX Remote), press Win for the Start menu.
- **On/off switch**: turn realDeX off when you just want plain mirroring.

## Requirements

- Android 12 or newer with Screen Cast (Miracast) to a TV. Developed on a realme 15 Pro (ColorOS, Android 17) and a Samsung Tizen TV.
- **[Stellar](https://github.com/roro2239/Stellar)** (or another Shizuku-compatible service) for the full experience: moving the mouse/keyboard to the TV, wide windows, closing windows, the Control Centre toggles, laptop control. realDeX works without it, with fewer features.
- One-time ADB setup so Android lets apps run on the cast screen (freeform windows):

```sh
adb shell settings put global force_desktop_mode_on_external_displays 1
adb shell settings put global enable_freeform_support 1
adb shell settings put global force_resizable_activities 1
adb shell settings put global enable_non_resizable_multi_window 1
adb shell settings put global override_desktop_experience_features 1
adb shell settings put global override_desktop_mode_features 1
adb reboot
```

## Setup

1. Install `realDeX.apk` from the [Releases](../../releases) page.
2. Open realDeX on the phone. On the **Setup** tab: allow "Display over other apps", turn on **realDeX rounded windows** (Accessibility), and allow realDeX in Stellar.
3. Cast your screen to the TV, then tap **Open desktop on TV**.
4. Connect a mouse and keyboard to the phone, or use realDeX Remote (below).

The **Settings** tab has the Material You / icon options and **Laptop control**.

## realDeX Remote (Windows)

Use your PC's keyboard and mouse on the TV desktop.

1. On the phone: realDeX → Settings → **Laptop control** → on. It shows the phone's address and a 6-digit code.
2. On the PC: run `realDeX Remote.exe` (from Releases), type the address and code, **Connect**.
3. Press **Win+0**: the keyboard and mouse now control the TV. Press **Win+0** again to get them back.
4. While controlling the TV: press **Win** to open the Start menu. Win+other keys work as shortcuts.

It creates a virtual USB keyboard and mouse on the phone (Linux UHID, through Stellar), so Android treats them like real ones. Phone and PC must be on the same Wi-Fi.

## Building

No Gradle needed:

- Android app: `build.ps1` (needs the Android SDK build-tools 37 and platform 36 at `E:\Android\Sdk`, change the path at the top, plus a JDK). Makes `realDeX.apk`, signed with a local debug key it creates.
- Windows app: `remote/build-remote.ps1` (uses the C# compiler that ships with Windows).

## How it works (short)

- The cast TV is a real second display in Android. realDeX opens its desktop there and launches apps onto it as freeform windows.
- An accessibility service (it only reads window positions, never their content) draws the taskbar, rounded corners, window animations and the window bar, so they survive the phone killing the app.
- Stellar gives shell access through the Shizuku protocol (`Shell.java` is a tiny hand-written client), used to move input devices to the TV, resize/close windows, toggle settings, and run the laptop-control server.

## Licence

MIT. Free to use, change and share.
