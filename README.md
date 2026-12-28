# Slate

A home screen for Android tablets that works like the one on an iPad: pages with free placement, a Dock with
recent apps, folders, wiggling edit mode, hold menus, App Library, pull-down search, and icons in Default, Dark,
Clear and Tinted looks. Android 13 or newer.

Slate is not made or approved by Apple, and contains no Apple artwork or fonts. The font is
[Inter](licenses/Inter-OFL.txt).

## Install

1. Download `slate.apk` from [the latest release](https://github.com/BigBahar/Slate-Launcher/releases/latest) and open it.
2. Open Slate and follow the welcome screen, which makes it the home app.

To go back, open Slate Settings and choose **Go back to another home app**.

## Updates

Slate looks for updates when it opens and every 6 hours. Slate Settings shows the installed version and any waiting
update. It installs by itself while the screen is off, if **Install updates by itself** is on. Android asks once for
permission to install, and may ask you to confirm the first update. Each download must match its published SHA-256
checksum, and Android refuses an APK signed with another key.

## Permissions

| Permission | Used for |
|---|---|
| See installed apps | The home screen and App Library |
| Internet | Updates only. Web searches open in your browser |
| Install apps | Slate's own updates |
| Contacts | Only if you turn on contact search |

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
| Look around | `status` `apps` `library` `search` `open` |
| Arrange | `place` `move` `remove` `layout` `folder-add` `folder-rename` `folder-out` `dock-add` `dock-remove` `page-move` `page-hide` |
| Set up | `settings` `wallpaper` `check-update` `backup` `restore` |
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

Release builds are signed with `~/.config/slate/release.keystore`, with its password in `signing.properties` beside it.
Neither is in this repository. **Keep an encrypted copy of that folder somewhere else.** If the key is lost, installed
copies can never be updated again: they would have to be uninstalled first.
