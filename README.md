# Slate

A home screen for Android tablets that works like the one on an iPad: pages with free placement, a Dock with
recent apps, folders, wiggling edit mode, hold menus, widgets, Smart Stacks, Today View, App Library, pull-down search, Control Center, and icons in Default, Dark,
Clear and Tinted looks. Android 13 or newer.

Slate is not made or approved by Apple, and contains no Apple artwork or fonts. The font is
[Inter](licenses/Inter-OFL.txt).

## Install

1. Download `slate.apk` from [the latest release](https://github.com/BigBahar/Slate-Launcher/releases/latest) and open it.
2. Open Slate. The welcome screen opens Android's list of home apps, where you choose Slate.

To go back, open Slate Settings and choose **Go back to another home app**.

## Widgets

Hold an empty place, tap the brush at the top left, then **Add Widget**. Slate has its own Clock, Calendar, Battery, Weather and Photos widgets
in four sizes, and lists the widgets of your other apps beside them. Drop a widget on another of the same size to make a
Smart Stack, and swipe up or down on it. Swipe past the first page for Today View. Hold a widget to change it or its size.

Weather data by [Open-Meteo.com](https://open-meteo.com/) ([CC BY 4.0](https://creativecommons.org/licenses/by/4.0/)). You choose the city by name;
Slate never asks where the tablet is. Photos keeps small copies of the pictures you choose, inside Slate. They are not part of `backup`.

## Dock and Control Center inside other apps

Open Slate Settings and choose **Allow** beside *Control Center, lock screen, and the Dock inside other apps*. Then:

- Swipe up a little from just above the bottom edge for the Dock.
- Swipe down from the top right corner for Control Center. Hold a control for its settings page. **+** lets you add, remove, resize and move controls.
- On the home screen Slate shows the time, date, Wi-Fi and battery itself. Swipe down from them for your notifications.

They never show on the lock screen, or while another app is the home app. **Close Gaps**, behind the brush in edit mode, moves apps up into empty places.

## Lock screen

Off at first. **Slate’s lock screen** in Slate Settings shows a large clock, the music that is playing and your notifications when the tablet wakes up. Swipe up to
open. It is a cover: your PIN, pattern or fingerprint stays Android’s, and Slate can neither see it nor skip it. With a PIN on the tablet the notifications show only the app
and how many there are, until you turn on **Show what notifications say** (it appears once Slate may see notifications).

## Dark mode

**Appearance** in Slate Settings: Auto follows the tablet, or choose Light or Dark. In the dark the panels are dark, Slate’s own wallpaper changes to its dark version, and a picture of your own is dimmed.

The **Slate** icon among your apps opens Slate Settings.

## Updates

Slate looks for updates when it comes to the front (at most once an hour) and every 6 hours in the background. Slate Settings shows the installed version and any waiting
update. A background check that runs while the screen is off also installs the update, if **Install updates by itself** is on. Android asks once for
permission to install, and may ask you to confirm the first update. Each download must match its published SHA-256
checksum, and Android refuses an APK signed with another key.

## Pages

A page has 6 columns and 4 rows, or 4 and 6 when the tablet is upright. Version 0.4 changed that from 6 by 5. Your layout moves over by itself, in the same order,
and what no longer fits goes to the next page. The old one stays on the tablet as `layout.6x5.json`.

## Backup

`slatectl backup` and `restore` keep the layout (pages, folders, Dock, widgets, Today View) and every setting. They do not keep your own
wallpaper, the pictures in Photos, or which apps you use most. On another tablet, widgets of other apps have to be connected again with a tap.

## Permissions

| Permission | Used for |
|---|---|
| See installed apps | The home screen and App Library |
| Internet | Updates, city search and the weather for the city you choose. Web searches open in your browser |
| Install apps | Slate's own updates |
| See the network | Checking for updates only when there is a connection |
| Contacts | Finding people in search. Asked only when you tap "Search contacts too" |
| Calendar | The Calendar widget. Asked only when you tap it |
| Notification access | The numbers on icons, and the title, artist and cover of the music that is playing in Control Center and on Slate’s lock screen. Slate reads what notifications say only for its lock screen, while that is on, and never saves it. Off until you allow it in Slate Settings |
| Accessibility | The Dock on top of other apps, Control Center, Slate’s lock screen, and its buttons for a screenshot, the lock screen and the power menu. Slate never reads what is on the screen; it is only told that a window changed, to take its Dock and Control Center away when another app becomes the home app. Off until you turn it on |
| Change system settings | Brightness and rotation lock in Control Center. Asked only when you use them |
| Do not disturb access | That button in Control Center. Asked only when you use it |
| Root (not needed) | With "Use root" on, Control Center switches Wi-Fi, Bluetooth, flight mode and dark mode itself. Without it, those buttons open Android's own page |
| Set wallpaper | Showing your wallpaper behind apps as they open |
| Start with the tablet | Keeping the 6-hour update check after a restart |
| Uninstall apps | The Uninstall button. Android always asks first |

## Command line

`cli/slatectl` controls Slate over adb, so a script or an AI agent can do what the screen does. It needs Python 3 and
`adb`. Copy it anywhere on your `PATH` (`build`, `install` without `--apk`, and `release` need this repository).

```sh
slatectl status --json
slatectl place Maps 0 3 2
slatectl folder-add Maps Clock --name Tools
slatectl settings set look tinted
slatectl layout get > layout.json
```

| Area | Commands |
|---|---|
| Look around | `status` `contact` `apps` `library` `search` `shortcuts` `open` `app-info` `open-setting` `web` |
| Arrange | `place` `move` `remove` `layout` `folder-add` `folder-rename` `folder-order` `folder-out` `dock-add` `dock-remove` `page-move` `page-hide` `close-gaps` |
| Widgets | `widgets` `widget-add` `widget-size` `widget-setup` `widget-stack` `widget-unstack` `stack-order` `today-move` `weather` `photos` `calendar` `badges` |
| Dock over other apps | `allow layer` `app-dock` |
| Lock screen | `allow layer` `lock-screen` `notifications` |
| Control Center | `allow layer` `allow brightness` `allow quiet` `control-center` `controls` `control` |
| Set up | `go` `allow` `settings` `wallpaper` `home-app` `uninstall` `check-update` `backup` `restore` |
| Develop | `build` `install` `release` |

Every command has `--help` with an example, and takes `--json` and `-s SERIAL`. Errors go to stderr with a non-zero
exit code. Only adb can use this channel: it needs a permission that ordinary apps cannot get.

## Build and test

JDK 17 and the Android SDK (platform 36).

```sh
./gradlew testDebugUnitTest          # layout, search and library rules
cli/slatectl build
cli/e2e.py -s emulator-5554          # real touches on a tablet emulator
cli/cli_test.sh emulator-5554        # every slatectl command
```

### Signing key

`slatectl build`, `install` (without `--apk`) and `release` need this key. Release builds are signed with `~/.config/slate/release.keystore`, with its password in `signing.properties` beside it.
Neither is in this repository. **Keep an encrypted copy of that folder somewhere else.** If the key is lost, installed
copies can never be updated again: they would have to be uninstalled first.
