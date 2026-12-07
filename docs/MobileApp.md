# JukeANator Mobile App (Capacitor)

The iOS and Android apps are a Capacitor wrapper around the same Web/Mobile UI the server serves at `/app/`. There is one UI codebase: `src/main/resources/static/app`. The `mobile` folder only holds the wrapper project.

Step-by-step procedures for the whole path to each store are in [ios-app-store-master-checklist.md](ios-app-store-master-checklist.md) and [android-google-play-master-checklist.md](android-google-play-master-checklist.md).

## How it works

- `mobile/scripts/sync-web.mjs` copies `src/main/resources/static/app` into `mobile/www` and replaces `www/js/config.js` with one that sets `apiBaseUrl` to the master server (default `https://www.jukeanator.com`).
- Capacitor bundles `mobile/www` into the native apps. The bundled page is loaded from the device itself (origin `capacitor://localhost` on iOS, `https://localhost` on Android), so `app.js` prefixes every REST call, the `/ws` websocket and every server-hosted image with `apiBaseUrl`.
- The server allows those two origins on `/api/**` via `corsConfigurationSource()` in `SecurityConfig`. The list can be overridden with the property `app.cors.allowed-origins` (comma-separated). The `/ws` SockJS endpoint already allows any origin (see `WebSocketConfig`).
- In the browser, `config.js` keeps `apiBaseUrl` empty, so nothing changes for web users.
- `mobile/www` and `mobile/node_modules` are generated and git-ignored. Never edit files in `www`; edit the web UI under `src/main/resources/static/app` and re-run the sync.
- The generated `mobile/android` and `mobile/ios` folders are native projects and should be committed (Capacitor's recommendation), because app icons, permissions and signing settings are edited there.

## Prerequisites

- Node.js, current LTS release (version 22 or newer), from nodejs.org. Capacitor's CLI requires it.
- Android: Android Studio (includes the Android SDK and an emulator). Works on Windows.
- iOS: no Mac is needed for day-to-day work. The iOS project is edited and synced on Windows, and [Codemagic](https://codemagic.io) compiles, signs and uploads it to TestFlight on its macOS machines (see "iOS builds with Codemagic" below). A Mac with Xcode is still useful for the iOS Simulator and for inspecting the app's WebView with Safari, neither of which runs on Windows.
- The server running the CORS change in `SecurityConfig` must be deployed to production before the app can talk to it.

## One-time setup

Run these from the `mobile` folder after installing Node.js. The first command installs the latest Capacitor packages and records their versions in `package.json`.

```
npm install @capacitor/core @capacitor/android @capacitor/ios
npm install -D @capacitor/cli
npm run sync-web
npx cap add android
```

The iOS project was added the same way, from Windows, on 2026-12-04 (`npx cap add ios`), and is committed as `mobile/ios`. It does not need to be added again. Capacitor 8 creates it as a Swift Package Manager project (`mobile/ios/App/CapApp-SPM/Package.swift`), so it needs neither CocoaPods nor a Mac; there is no `Podfile`.

On this PC, PowerShell's execution policy blocks `npm.ps1`, so run `npm.cmd` and `npx.cmd` instead of `npm` and `npx`.

## Day-to-day workflow

After changing the web UI, copy it into the native projects and open the IDE:

```
npm run android
```

or on a Mac:

```
npm run ios
```

Both run `sync-web`, then `cap sync` (copies `www` into the native projects and updates plugins), then open Android Studio or Xcode, where the app is run on an emulator or a connected phone.

Without a Mac, run `npm.cmd run sync` instead. It updates both `mobile/android` and `mobile/ios` without opening an IDE. Commit the result and push it, then start an iOS build in Codemagic.

When a plugin has been added or upgraded (any change to `mobile/package.json`, including one pulled from git), first run `npm.cmd install` in the `mobile` folder, then sync. Every npm command here runs in `mobile`; in the repository root, `npm install` fails with "Could not read package.json" (ENOENT). Commit the updated `mobile/package-lock.json` with the plugin change, because Codemagic's iOS build runs `npm ci`, which installs exactly what the lock file lists. Use `npm run sync` (or `npm run android`), not `cap sync` alone, which skips copying the web UI.

```
cd C:\dev-wks\projects\jukeanator-engine\mobile
npm.cmd install
npm.cmd run sync
```

`cap sync` warns "does not have a Package.swift" for any plugin that does not support Swift Package Manager. Such a plugin is left out of the iOS build without any other error, so treat that warning as a failure: upgrade the plugin or replace it.

To point a build at a different master (for example a test server), set `JUKEANATOR_API_BASE_URL` for that run. In PowerShell:

```
$env:JUKEANATOR_API_BASE_URL = 'https://test.example.com'; npm run sync
```

## Run on an Android phone over USB

Use this to test a change on a real phone (the owner's Samsung Galaxy S24+) before uploading a build to Google Play. A real phone is better than the emulator on this PC, which has 8 GB of RAM.

### Before you start

- The app talks to the server in `JUKEANATOR_API_BASE_URL` (production, `https://www.jukeanator.com`, by default), never to the server running on this PC: the Android WebView blocks plain `http://` servers such as `http://localhost:8080`. So any server-side part of the change must be deployed to production first, or the app runs the new UI against the old server.
- USB debugging must be on (once per phone): Settings, About phone, tap **Build number** seven times; then Settings, System (or directly), Developer options, turn on **USB debugging**.
- Uninstall any copy of JukeANator installed from Google Play. It is signed with a different key, so Android Studio cannot install its build over it. (The reverse also applies: uninstall the Android Studio copy before installing a Play test release.)
- Connect the phone by USB and tap **Allow** on the phone's prompt the first time.

### Build and run

In PowerShell, from the `mobile` folder. Run `npm.cmd install` only when `mobile/package.json` changed (a plugin added or upgraded, or such a change pulled from git):

```
cd C:\dev-wks\projects\jukeanator-engine\mobile
npm.cmd install
npm.cmd run android
```

`npm.cmd run android` copies the current web UI into the app, runs `cap sync`, and opens Android Studio. Then, in Android Studio:

1. File, **Sync Project with Gradle Files** (the elephant icon at the top right), and wait for it to finish in the bottom status bar. A Gradle sync is needed after every sync from the command line; without it, Android Studio may build the old web files or plugins.
2. Select the phone in the device list at the top.
3. Click the green **Run** button. The app installs and opens on the phone.

If Android Studio is already open, `npm.cmd run sync` instead of `npm.cmd run android` does the same copy without opening another window; then continue with step 1.

### After testing

- To see the app's console and network requests, open `chrome://inspect` in Chrome on the PC while the phone is connected, and click **inspect** under the JukeANator WebView. Its Console can also change `localStorage`, for example to test persistent sign-in with an expired JWT (see [PersistentSignIn.md](PersistentSignIn.md)).
- Before uploading to Google Play, increase `versionCode` in `mobile/android/app/build.gradle` and build the signed bundle (Google checklist, Part 2, "Build").
- The sync also updated `mobile/ios`; commit those changes with the Android ones, so the next iPhone build has the same web UI.

## Testing notes

- The Android app's page origin is `https://localhost`, so it cannot call a plain `http://` server (the WebView blocks it as mixed content). Test against an HTTPS server such as production, after the CORS change is deployed there.
- The app identifier is `com.jukeanator.app` (`appId` in `mobile/capacitor.config.json`), used as both the iOS bundle ID and the Android application ID. It becomes permanent once an app is uploaded to either store, so never change it.
- Email verification links open `https://www.jukeanator.com/app/?verify=...` in the phone's browser, not in the app. After verifying, the user signs in inside the app as usual. Opening those links directly in the app (App Links / Universal Links) is a later enhancement.

## App icon and splash screen

The icon is the "J" from the JukeANator wordmark and the splash screen is the whole wordmark, both on black (the Web/Mobile UI's background). Both come from `src/main/resources/static/images/JukeANatorLogo.png`. The website's `android-chrome-*.png` and `apple-touch-icon.png` were not usable: their grey checkerboard background is painted into the image, not real transparency.

- `mobile/scripts/make-icon-sources.ps1` builds the source images in `mobile/assets`: `icon-only.png` (full icon), `icon-foreground.png` and `icon-background.png` (Android adaptive icon layers), `splash.png` and `splash-dark.png`. It isolates the J by masking out the neighboring letters, with pixel coordinates specific to that logo file.
- `npm run assets -- --android` or `npm run assets -- --ios` runs `@capacitor/assets`, which generates every icon and splash size into the native projects. Both work on Windows. On iOS it writes the 1024x1024 App Store icon (no transparency, as Apple requires; iOS derives the smaller sizes from it) to `mobile/ios/App/App/Assets.xcassets/AppIcon.appiconset`, and light and dark splash images to `Splash.imageset`. The iOS assets were generated on 2026-12-04.
- Android 12 and later do not show `splash.png`; they show the app icon on the color `windowSplashScreenBackground` (set to black in `mobile/android/app/src/main/res/values/styles.xml`).

To change the artwork, replace the files in `mobile/assets` (or edit and re-run the script), then run the `npm run assets` command again and rebuild the app. The command overwrites `mobile/android/app/src/main/AndroidManifest.xml` formatting; that change is harmless.

## Native features

- **Geo-fence location.** The web UI reads the position with `navigator.geolocation`. In the Android app, Capacitor's WebView asks the patron for the location permissions declared in `AndroidManifest.xml`. On iOS, the WebView asks for permission using the `NSLocationWhenInUseUsageDescription` text in `mobile/ios/App/App/Info.plist`.
- **Voice search.** A microphone button in the search bars uses the phone's own speech recognizer through the `@capacitor-community/speech-recognition` plugin. `app.js` calls it through Capacitor's native bridge (`Capacitor.nativePromise`), because the UI loads no bundler or `@capacitor/core`, and shows the button only when the plugin is in the build. On Android the plugin adds the microphone permission itself. On iOS, the permission prompts use the `NSMicrophoneUsageDescription` and `NSSpeechRecognitionUsageDescription` texts in `Info.plist`; without them iOS would close the app the first time the microphone is tapped. The plugin was upgraded from 7.0.1 to 8.0.0 on 2026-12-04, because 7.x does not support Swift Package Manager and was left out of the iOS build. The methods and events `app.js` uses did not change. The Android release in Google Play internal testing (1.0, `versionCode` 1, 2026-11-26) was built with 7.0.1, so the next Android upload is the first Android build with 8.0.0. After pulling a change to `mobile/package.json`, run `npm install` in `mobile` before `npm run android`.

## iOS project settings

These were set by hand in `mobile/ios/App/App/Info.plist`, which `cap sync` does not overwrite:

- `NSLocationWhenInUseUsageDescription`: "JukeANator uses your location to confirm you are at the venue when you queue a song on its jukebox."
- `NSMicrophoneUsageDescription`: "JukeANator uses the microphone for voice search, so you can say the song or artist you are looking for."
- `NSSpeechRecognitionUsageDescription`: "JukeANator uses speech recognition to turn your voice search into text. Your voice is not sent to JukeANator."
- `ITSAppUsesNonExemptEncryption` is `false`: the app uses only standard HTTPS, so App Store Connect does not ask the export-compliance question on every upload.

Add a usage text for every new permission a feature needs, in the same plain style, before the build that uses it: `NSCameraUsageDescription` for QR code scanning, and a mention of nearby venues in the location text once the location picker is sorted by distance. Do not add a text for a feature that is not in the build; App Review can question it.

The version shown to users (`MARKETING_VERSION`, now 1.0.1, matching Android's `versionName`) is in `mobile/ios/App/App.xcodeproj/project.pbxproj`, in two places (Debug and Release). Change both before a release with a new version number. The build number is set automatically by Codemagic.

## iOS builds with Codemagic

[codemagic.yaml](../codemagic.yaml) at the repository root defines one workflow, `ios-testflight`, which is started by hand in the Codemagic web UI. On a Codemagic Mac it:

- runs `npm ci` in `mobile`, because the Swift package for the speech-recognition plugin is read from `mobile/node_modules`;
- copies the web UI into `mobile/www` (with `JUKEANATOR_API_BASE_URL` from the YAML, production by default) and runs `npx cap sync ios`;
- applies the App Store signing for `com.jukeanator.app`, using the certificate and provisioning profile stored in Codemagic;
- sets the build number to one more than the newest build in TestFlight, by editing `CURRENT_PROJECT_VERSION` in the project file (the project is not set up for Apple's `agvtool`);
- builds the signed `.ipa` and uploads it to App Store Connect, where it appears in TestFlight for internal testers.

Codemagic builds what is on GitHub, so commit and push before starting a build.

### One-time setup before the first build

Apple side, all in a browser (click by click in [apple-appstore-submission-checklist.md](apple-appstore-submission-checklist.md), Part 12):

- Enroll in the Apple Developer Program (99 USD per year) as the organization Digital Jukebox Technologies, L.L.C., using the D-U-N-S number already used for Google Play. First check that Apple's D-U-N-S lookup tool finds the company under its exact legal name. Enroll with an Apple Account for `tom.myers@jukeanator.com` that has two-factor authentication on. Apple verifies the company, often with a phone call, which usually takes a few business days. Then sign in, accept the Apple Developer Program License Agreement, and pay the fee. Progress: submitted on the website 2026-12-05 (enrollment ID P7M7327R67), accepted by Apple 2026-12-06, license agreement accepted, fee paid and membership active 2026-12-07 (App Store Connect opened as Digital Jukebox Technologies, L.L.C. the same day, although Apple allows up to 48 hours). Also done 2026-12-07: Team ID **6HGC365Y5V** noted, EU trader status declared as Trader (Active), and the App ID `com.jukeanator.app` registered.
- (done 2026-12-07) Register the App ID `com.jukeanator.app` (Certificates, Identifiers & Profiles, Identifiers).
- (done 2026-12-07) Create the app record in App Store Connect (Apps, New App) and note its numeric Apple ID (App Information): JukeANator, Apple ID 6844036861.
- (done 2026-12-07) Create an App Store Connect API key for Codemagic (Users and Access, Integrations, App Store Connect API, Team Keys) with App Manager access: key `Codemagic`, Key ID `Y9RVVQX37S`, Issuer ID `879bb04c-fa15-46a7-bc61-4f4d2c1f7d47`. Apple allows the `.p8` download only once; the file `AuthKey_Y9RVVQX37S.p8` is in `C:\Users\jukeanator\keystores\`, next to the Android upload keystore, and never goes in git. Keep a backup copy.

Codemagic side (click by click in the same checklist, Part 11, section 5):

- Commit and push `codemagic.yaml`, `mobile/ios` and the `mobile/package.json` and `package-lock.json` changes.
- Sign up at codemagic.io with GitHub, giving the Codemagic GitHub App access to `jukeanator-engine` only. The free plan needs no credit card.
- Add the repository as an application and choose `codemagic.yaml` as its configuration.
- (done 2026-12-07) Settings, Integrations, Developer Portal: the API key is uploaded with its Key ID and Issuer ID, named `JukeANator App Store Connect`. This name must match `integrations.app_store_connect` in `codemagic.yaml`.
- (done 2026-12-07) Code signing identities: an Apple Distribution certificate was generated from that integration (`jukeanator_apple_distribution.p12` in `C:\Users\jukeanator\keystores\`, password kept outside git, expires 2027-12-07). The App Store provisioning profile `JukeANator App Store` for `com.jukeanator.app` was created at developer.apple.com and fetched into Codemagic.
- (done 2026-12-07) Set `APP_STORE_APPLE_ID` in `codemagic.yaml` to the app's numeric Apple ID (6844036861), and push.
- (done 2026-12-07) Start a build of the "iOS TestFlight" workflow on `main`. The start dialog defaults to the compile-check workflow, so switch it. The first signed build (commit 5149fc1) took 2 min 40 s after waiting in the queue for a macOS machine.
- (done 2026-12-07) In App Store Connect (Apps, JukeANator, TestFlight tab), build 1 was processed within minutes ("Ready to Submit", no export-compliance question, because `Info.plist` declares no non-exempt encryption). Internal group "JukeANator testers" created with automatic distribution on (cannot be changed later), so every new Codemagic build reaches it; Thomas Myers added as a tester.
- (done 2026-12-07) First install: the invitation email (to `tom.myers@jukeanator.com`) was forwarded to a housemate with an iPhone, who installed TestFlight with their own Apple Account, tapped View in TestFlight on the phone, accepted, and opened the app. It started and appeared to work; thorough testing is still to do.

Testers: internal testers must be App Store Connect users of the team (up to 100). Each invitation link works once and is then tied to the Apple Account that redeemed it, so forwarding works for one person per invitation. For anyone else, create an External Testing group, fill in Test Information, and pass the one-time Beta App Review (often about a day); then invite by email or share a public TestFlight link. Apple sets no minimum number of testers or testing period before App Store submission.

Testing without a Mac: Windows has no iOS Simulator, so iOS testing is done on a real iPhone with the TestFlight app (no iPhone of our own yet; a housemate's is used). Most of the UI can be checked first in a desktop browser, since it is the same Web/Mobile UI. Only the native parts (voice search, the permission prompts, payment methods in the WebView, safe areas around the notch) need the iPhone.

## Still to do

- Before the next Android upload (`versionCode` 3), retest voice search on Android with plugin 8.0.0: `npm.cmd run sync`, then Sync Project with Gradle Files in Android Studio, then run it on the phone. Deferred while the iPhone app is the priority; the internal testing release already out uses 7.0.1 and is not affected.
- iPhone testing of TestFlight build 1 (the setup and first install are done, 2026-12-07): voice search, the microphone, speech and location permission prompts, the geo-fence, Add Funds payment methods in the WebView, and safe areas around the notch.
- Native plugins: a barcode scanner for jukebox QR codes, and push notifications. The geo-fence already works in the Android app through the WebView's location access (`AndroidManifest.xml` declares the location permissions); on iOS it uses the `Info.plist` location text and has not been tested on an iPhone yet.
- Store submission: see [apple-appstore-submission-checklist.md](apple-appstore-submission-checklist.md) and [google-appstore-submission-checklist.md](google-appstore-submission-checklist.md).
- Verify each Add Funds payment method inside the app's WebView: card entry (Hosted Fields) first; PayPal, Venmo and Google Pay may need native plugins.
- Store accounts: both done. Apple Developer Program membership active 2026-12-07 (organization); Google Play Console organization account created 2026-11-26. All Apple account steps are done (2026-12-07): Team ID, EU trader status, App ID, the app record (Apple ID 6844036861) and the App Store Connect API key (Key ID Y9RVVQX37S). The Codemagic integration, distribution certificate and App Store profile are also done (2026-12-07). The first signed "iOS TestFlight" build (commit 5149fc1) finished on Codemagic in 2 min 40 s and uploaded to App Store Connect. Build 1 processed in TestFlight the same day; the internal group "JukeANator testers" (automatic distribution) has Thomas Myers as tester, and the forwarded invitation was redeemed on a housemate's iPhone, where the app opened and appeared to work. Next: thorough testing on an iPhone (voice search, location prompt, Add Funds payment methods, safe areas). For testers who are not App Store Connect users, use an External Testing group (Beta App Review, then email invites or a public link). Apple has no minimum tester count before submission.
- Once the store listings exist, set `mobile-app.ios-store-url` and `mobile-app.android-store-url` in the production `application.yml` so the `/get-app` QR code sends phones to the stores.
