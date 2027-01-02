# KyaniteLauncher

Small, fast Android launcher with the Kyanite look. No third party libraries. The network is used only by the optional updates, off by default.

<img width="2630" height="3758" alt="ebbaf6c4-7794-49d3-81e4-bcb7ea1c2249" src="https://github.com/user-attachments/assets/4e8b7769-981f-45a9-86e5-6c8bd54bc520" />  

-----  

<img width="1874" height="5270" alt="b2edb2d8-a034-4a36-b51d-3060a248d6af" src="https://github.com/user-attachments/assets/ad1eea1a-b4de-4efa-996e-65b457878edd" />

&nbsp;
  
- Modes: **Search bar**, **Grid** and **Kyanite terminal**. In terminal mode Home opens [KyaniteAndroid](https://github.com/StringManolo/KyaniteAndroid); Back returns to the search bar.
- With the `phone` command of KyaniteAndroid: `phone launcher status|mode|theme|hide|lock`; `unhide`, `unlock` and opening a locked app ask for your screen lock.
- Terminal is the default mode when KyaniteAndroid is installed. A recovery notification (on by default) switches to Bar or Grid, or to another launcher.
- Nine themes, independent from the keyboard and the desktop.
- Hide and lock apps (the lock uses your screen lock and only covers opening from this launcher).
- Gestures in grid mode: swipe up to search, swipe down for notifications.
- The `phone` command's permissions (contacts, SMS, calls, brightness, notifications) belong to the launcher, All are off until granted in **Phone commands**; sending an SMS and calling ask every time.
- Updates from the GitHub releases (Settings > Updates): off, manual or automatic.
- Android 7 or newer.

Build: push to GitHub and download the APK from the Actions tab, or `gradle assembleDebug`.
