# KyaniteLauncher

Small, fast Android launcher with the Kyanite look. No internet permission, no third party libraries.

- Modes: **Search bar**, **Grid** and **Kyanite terminal**. In terminal mode Home opens [KyaniteAndroid](https://github.com/StringManolo/KyaniteAndroid); Back returns to the search bar.
- With the `phone` command of KyaniteAndroid: `phone launcher status|mode|theme|hide|lock`; `unhide`, `unlock` and opening a locked app ask for your screen lock.
- Terminal is the default mode when KyaniteAndroid is installed. A recovery notification (on by default) switches to Bar or Grid, or to another launcher.
- Nine themes, independent from the keyboard and the desktop.
- Hide and lock apps (the lock uses your screen lock and only covers opening from this launcher).
- Gestures in grid mode: swipe up to search, swipe down for notifications.
- The `phone` command's permissions (contacts, SMS, calls, brightness, notifications) belong to the launcher, which has no internet. All are off until granted in **Phone commands**; sending an SMS and calling ask every time.
- Android 7 or newer.

Build: push to GitHub and download the APK from the Actions tab, or `gradle assembleDebug`.
