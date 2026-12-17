# Outlet Popup App

An Android app that opens the bundled `index.html` page in a translucent,
resizable activity window. The window starts at 90% of the screen width and 75%
of the screen height. Drag its title bar to move it, drag the bottom-right
corner to resize it, or use the title-bar buttons to minimize, maximize, or
close it.

The window is part of the Outlet app and does not appear over other apps. It
does not require `SYSTEM_ALERT_WINDOW` permission or a background service.

Timed tasks can optionally schedule a one-time alarm for the next occurrence of
their selected time. Android may ask for notification, exact-alarm, and
full-screen notification access. The alarm card can appear over the lock screen;
when the device is unlocked, Android may show it as a heads-up notification
instead. Alarm volume follows the device's system alarm-volume setting.

## Build

Open the project in Android Studio or build it with Gradle:

```shell
./gradlew :app:assembleDebug
```

The debug APK is written to
`app/build/outputs/apk/debug/app-debug.apk`. GitHub Actions builds and uploads
this APK for pushes, pull requests, and manual workflow runs.
