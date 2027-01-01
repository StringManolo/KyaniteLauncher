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
- ⬜ Lock the screen, power off, restart (needs device admin, accessibility or root).
- ⬜ Airplane mode, mobile data, configure APNs and DNS (needs root or ADB grants).
- ⬜ Search and join Wi-Fi networks.
- ⬜ Lock screen wallpaper, ringtones and other sounds.
- ⬜ Blue light filter.
- ⬜ App permissions, clear cache, force stop, clear app data (needs root or Shizuku).
- ⬜ Choose the default app per file type; open a file with a given app.

### Advanced settings (like [SetEdit](https://github.com/MuntashirAkon/SetEdit))
- ✅ Read and write system / secure / global settings (`phone set`). Writing secure and global needs one ADB grant: `adb shell pm grant io.github.stringmanolo.KyaniteLauncher android.permission.WRITE_SECURE_SETTINGS`. Android refuses unknown system keys.
- ✅ Warning popup and unlock code (1337) before allowing writes; every write is confirmed on screen.

### KyaniteAndroid from the terminal
- ✅ Change its appearance from the terminal (theme, font, window mode, desktop): `phone kyanite`. One line with several settings works as a profile. Security settings are deliberately left out.

## Replacing Android screens
- ✅ Full screen launcher without status bar.
- ⬜ Own lock screen (opt-in): pattern, PIN, unlock by moving the phone.
- ⬜ Own gestures or buttons (home, back, recents), switchable from `phone`.
- ⬜ Own recents screen.
- ⬜ Own status bar and quick settings.
- ⬜ In general: replace as much of the phone UI as possible with terminal commands (apps keep their own interfaces).

## Visuals
- Remake grid and search bar (specially grid) witth a bunch of prototypes and comparations
- Add remaining themes and swap them from the KyaniteAndroid desktop themes selector too so everything is in Sync. Probably move the desktop themes selector to apparence, so everything can be swapped there. 

## Meta
- Add workflow to create release on tag 

### Genreal
- Back should hidden the keyboard when shown
- Back should not go back to list from terminal (terminal is the default)

