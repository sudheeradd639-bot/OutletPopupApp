# Outlet Popup App

An Android app that displays the bundled `index.html` page in a movable floating
window. On first launch, tap **Grant overlay permission** and allow Outlet to
display over other apps. Then tap **Open Outlet**.

The popup's title bar can be dragged. Its minimize button collapses the popup to
the title bar, maximize toggles between the default and full-screen sizes, and
close dismisses it.

## Build

Open the project in Android Studio or build it with Gradle:

```shell
./gradlew :app:assembleDebug
```

The debug APK is written to
`app/build/outputs/apk/debug/app-debug.apk`. GitHub Actions also builds and
uploads this APK for pushes, pull requests, and manual workflow runs.
