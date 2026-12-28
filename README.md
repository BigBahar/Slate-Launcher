# Slate

A home screen for Android tablets that works like the one on an iPad: pages with free placement, a Dock with
recent apps, folders, wiggling edit mode, hold menus, App Library, pull-down search, and icons in Default, Dark,
Clear and Tinted looks. Android 13 or newer.

Slate is not made or approved by Apple, and contains no Apple artwork or fonts. The font is
[Inter](licenses/Inter-OFL.txt).

## Install

1. Download `slate.apk` from [the latest release](https://github.com/BigBahar/Slate-Launcher/releases/latest) and open it.
2. Open Slate. The welcome screen opens Android's list of home apps, where you choose Slate.

To go back, open Slate Settings and choose **Go back to another home app**.

## Updates

Slate looks for updates when it comes to the front (at most once an hour) and every 6 hours in the background. Slate Settings shows the installed version and any waiting
update. A background check that runs while the screen is off also installs the update, if **Install updates by itself** is on. Android asks once for
permission to install, and may ask you to confirm the first update. Each download must match its published SHA-256
checksum, and Android refuses an APK signed with another key.

## Permissions

| Permission | Used for |
|---|---|
| See installed apps | The home screen and App Library |
| Internet | Updates only. Web searches open in your browser |
| Install apps | Slate's own updates |
| Contacts | Finding people in search. Asked only when you tap "Search contacts too" |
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
| Look around | `status` `apps` `library` `search` `shortcuts` `open` `app-info` `open-setting` `web` |
| Arrange | `place` `move` `remove` `layout` `folder-add` `folder-rename` `folder-order` `folder-out` `dock-add` `dock-remove` `page-move` `page-hide` |
| Set up | `settings` `wallpaper` `home-app` `uninstall` `check-update` `backup` `restore` |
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
