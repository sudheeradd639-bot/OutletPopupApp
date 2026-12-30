# Nexora

Nexora is a personal productivity app with tasks, timers, a counter, step
tracking, music, a translator, and a 500-page diary. Its existing Android app
opens the bundled `index.html` page in a floating overlay. The window starts at
90% of the screen width and 75% of the screen height. Drag its title bar to move
it, drag the bottom-right corner to resize it, or use the title-bar buttons to
minimize, maximize, or close it. Android requires the app to be allowed to
display over other apps; the app requests this access when first opened.

The overlay supports selecting multiple audio files, voice input, speech, and
scheduled alarms. Alarm notifications and the lock-screen alarm card remain
available when the overlay is closed.

Timed tasks can optionally schedule a one-time alarm for the next occurrence of
their selected time. Android may ask for notification, exact-alarm, and
full-screen notification access. The alarm card can appear over the lock
screen; when the device is unlocked, Android may show it as a heads-up
notification instead. Alarm volume follows the device's system alarm-volume
setting.

## Existing Android app

Open the project in Android Studio or build it with Gradle:

```shell
./gradlew :app:assembleDebug
```

The debug APK is written to
`app/build/outputs/apk/debug/app-debug.apk`. GitHub Actions builds and uploads
this APK for pushes, pull requests, and manual workflow runs.

## Capacitor Android app

The Capacitor target uses the same web app from `app/src/main/assets` and is
kept in the `android/` directory alongside the existing Android project.
Requires Node.js and Java 21. The existing Android project and CI build still
use Java 17.

```shell
npm install
npm run android:sync
npm run android:apk
npm run android:aab
```

The release APK and Android App Bundle (AAB) are created under
`android/app/build/outputs/`. Configure release signing in Android Studio or
Gradle before distributing a release build. Before the first Play Store
release, replace the example `com.example.outletpopupapp` application ID with
an ID owned by the publisher, and use that same ID in the Play Store URL in
`version.json`.

### Publish an update

For every Play Store release:

1. Increase `versionCode` by at least 1 (never reuse a code) and update
   `versionName` in `android/app/build.gradle`, `app/build.gradle.kts`, and
   `version.json`.
2. Update the installed-version constants in
   `app/src/main/assets/index.html` (`APP_VERSION_CODE` and
   `APP_VERSION_NAME`), keep the bundled `app/src/main/assets/version.json`
   in sync, and add release notes to `CHANGELOG.md`.
3. Build a signed bundle with `npm run android:aab`. Upload
   `android/app/build/outputs/bundle/release/app-release.aab` to the Play
   Console, complete the release checks, and publish or roll out the release.
4. Publish the updated root `version.json` at the update manifest URL configured
   in `app/src/main/assets/index.html`. The manifest must be reachable over
   HTTPS without authentication (for example, make a raw GitHub file public or
   host it on a public static site). If using a different host, update
   `UPDATE_MANIFEST_URL` before building. Set `forceUpdate` to `true` only when
   users must install the release immediately; otherwise `Later` remains
   available.

The app checks the remote manifest at startup and when users tap **Check for
Updates**. Update checks need an internet connection. The app cannot update
itself silently; **Update Now** opens the configured Google Play listing.
The configured listing and public manifest must be live before users can
receive Play Store updates.
