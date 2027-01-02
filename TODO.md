# TODO

✅ done (compiled, **not yet tested on a phone**) · ⬜ pending

## Core
- ✅ Terminal is the default launcher mode (when KyaniteAndroid is installed).
- ✅ Recovery mode: a notification to switch mode or launcher. Enabled by default, can be turned off.
- ⬜ Robustness when KyaniteAndroid is missing or the installed system is broken.
  - ✅ Missing KyaniteAndroid: falls back to the search bar.
  - ⬜ Detect a broken system (terminal closes at once) and fall back.
- ✅ "Set up everything" button: ask for all permissions and make it the default launcher in one guided flow (will include the lock screen and gestures once they exist).
- ⬜ Language switching (SetEdit strategy).
- ✅ App updates from the GitHub releases: off (default), manual or automatic.

## The `phone` command
- ✅ Sudo mode: every command asks for confirmation on screen (on by default, only changeable in KyaniteAndroid settings).
- ✅ TAB completion of subcommands (`phone completion`; needs the line added to the Kyanite rootfs).
- ✅ Ask for permissions from the terminal (`phone permission <name>`), accepted on a popup. Android only lets you revoke them in its own screen.
- ⬜ A CLI that replaces the settings menus.

### Device control
- ✅ Volume, brightness, torch, battery, Wi-Fi and Bluetooth on/off.
- ✅ Rotation, font size, screen timeout.
- ✅ Vibrate, silent and normal modes.
- ✅ Uninstall apps (Android asks you to confirm).
- ⬜ Install APKs from the terminal.
- ✅ Rename apps.
- ✅ Device info (model, versions, IP, memory, storage) and sensor values.
  - Android does not give apps the MAC address or, reliably, the phone number.
- ✅ Shortcuts to APN, VPN, accounts, battery, notifications, default apps and developer screens.
- ✅ Lock the screen and open the power menu (`phone screen`, optional accessibility service).
- ⬜ Power off and restart without touching the menu (needs root).
- ✅ Back, home, recents, notifications, quick settings and screenshot from the terminal.
- ⬜ Airplane mode, mobile data, configure APNs and DNS (needs root or ADB grants).
- ✅ Search Wi-Fi networks (`phone wifi scan`).
- ⬜ Join a Wi-Fi network from the terminal.
- ⬜ Lock screen wallpaper, ringtones and other sounds.
- ✅ Blue light filter (`phone nightlight`).
- ⬜ App permissions, clear cache, force stop, clear app data (needs root or Shizuku).
- ⬜ Choose the default app per file type; open a file with a given app.

### Advanced settings (like [SetEdit](https://github.com/MuntashirAkon/SetEdit))
- ✅ Read and write system / secure / global settings (`phone set`). Writing secure and global needs one ADB grant: `adb shell pm grant io.github.stringmanolo.KyaniteLauncher android.permission.WRITE_SECURE_SETTINGS`. Android refuses unknown system keys.
- ✅ Warning popup and unlock code (1337) before allowing writes; every write is confirmed on screen.

### KyaniteAndroid from the terminal
- ✅ Change its appearance from the terminal (theme, font, window mode, desktop): `phone kyanite`. One line with several settings works as a profile. Security settings are deliberately left out.

## Replacing Android screens
- ✅ Full screen launcher without status bar.
- ✅ Own lock screen (opt-in): PIN or pattern, and unlock by shaking the phone.
  - Deliberately fail-safe, so not a security barrier: not shown after a reboot unless you tick the option (off by default), "Emergency call" moves it aside for 30 seconds, and it steps aside for calls and alarms. Keep Android's screen lock for real protection.
  - ✅ Show notifications on it (opt-in).
- ⬜ Own gestures or buttons (home, back, recents), switchable from `phone`.
- ✅ Recent apps from the terminal (`phone recents`).
- ⬜ Own graphical recents screen.
- ⬜ Own status bar and quick settings.
- ⬜ In general: replace as much of the phone UI as possible with terminal commands (apps keep their own interfaces).

## Visuals
✅ Remake grid and search bar: 1:1 with the Huawei paged home and KISS, only the colours change with the theme (not yet compared on a phone).
- ✅ Add the remaining themes (24) and keep them in sync: the desktop theme selector is now in KyaniteAndroid > Appearance and also themes the launcher.

## Meta
- ✅ Workflow that publishes a release on every `v*` tag.

## General
- ✅ Back hides the keyboard when it is shown.
- ✅ Back does not leave the terminal when it is the launcher mode (needs the KyaniteAndroid patch).

✅ Full screen on by default, notch included; lock screen covers the status bar and closes the shade.
✅ "Use theme dock": each desktop theme's dock instead of search, grid or terminal (not yet tried on a phone).
⬜ Own recents screen and gestures (Android does not let a normal app replace them: needs root).
- ✅ Workspaces with icons over the theme docks, export and import of the settings (not yet tried on a phone)
