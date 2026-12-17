# Master Checklist: Android App from a Windows PC to Google Play

A start-to-finish procedure for turning a web UI into an Android app with Capacitor and publishing it on Google Play. Everything is done on a Windows PC with Android Studio and in a web browser; no cloud build service is needed.

This is the route taken for JukeANator in November 2026. The JukeANator values are given as examples so that the procedure can be repeated for another app, or for this one on a new PC. The detailed, JukeANator-specific record (with the review arguments and policy answers) is [google-appstore-submission-checklist.md](google-appstore-submission-checklist.md); the iPhone equivalent of this document is [ios-app-store-master-checklist.md](ios-app-store-master-checklist.md).

Status markers: (done) means done for JukeANator; (not yet) means not done for JukeANator yet, so the steps are from Google's documentation rather than from experience. Google changes Play Console from time to time; the order of the steps matters more than the exact menu names.

---

## Reference values (JukeANator)

- Legal entity: Digital Jukebox Technologies, L.L.C. (organization), D-U-N-S 080181666, 325 E 7th St, Royal Oak, MI 48067-2711.
- Owner Google account: `tom.myers@jukeanator.com` (a Google account on an existing address, no Gmail mailbox). The owner cannot be changed later. Public contact email: `support@jukeanator.com`.
- Developer name on Google Play: JukeANator. Developer account created 2026-11-26.
- Application ID (package name): `com.jukeanator.app`. The same value is the iOS bundle ID. Permanent once uploaded; package names are never reusable.
- Upload keystore: `C:\Users\jukeanator\keystores\jukeanator-upload.jks`, key alias `upload`, valid 25 years. Never in git; keep a backup and both passwords in a password manager.
- Play App Signing: Google-generated app signing key; the keystore above is only the upload key.
- Internal testing: release 1 (versionName 1.0, versionCode 1, 2026-11-26), tester email list `JukeANator testers`.
- Test phone: Samsung Galaxy S24+.

---

## Phase 1: Decisions to make first

- [ ] (done) Developer account type: **organization**. A personal account created after November 2023 must run a closed test with at least 12 testers for 14 days before it can publish; an organization account does not. An organization needs a **D-U-N-S number** and shows the company details publicly.
- [ ] (done) The **owner Google account**, on the company's domain. Its owner can never be changed. Use it in a separate browser (JukeANator: Edge) so it does not mix with a personal Google account.
- [ ] (done) The **application ID** (reverse domain, for example `com.jukeanator.app`). Use the same one for Android and iOS. Never reuse an old app's ID (an old prototype's `com.djt.jukeanator.mobile` stays taken forever).
- [ ] (done) How the app earns money. JukeANator sells song credits for a physical service through Braintree, outside Google Play Billing, so no merchant account or payout bank details are needed at Google.
- [ ] (done) Costs: a one-time 25 USD registration fee.

## Phase 2: Windows tools

- [ ] (done) Node.js LTS, version 22 or newer: `winget install OpenJS.NodeJS.LTS`, then open a new PowerShell window and check `node --version`.
- [ ] (done) If PowerShell says "npm.ps1 cannot be loaded because running scripts is disabled", type `npm.cmd` and `npx.cmd` instead of `npm` and `npx` (used throughout below), or allow local scripts once with `Set-ExecutionPolicy -Scope CurrentUser RemoteSigned`.
- [ ] (done) Android Studio: `winget install Google.AndroidStudio`. Start it, choose "Do not import settings", the **Standard** install type, accept every license (select each in the list on the left), and Finish to download the Android SDK (several GB). Do not create a project. If the wizard was skipped, set the SDK location in Tools, SDK Manager (default `%LOCALAPPDATA%\Android\Sdk`).
- [ ] (done) **Gradle needs JDK 21.** Android Studio bundles a JDK 25, which Gradle 8.14.3 (used by Capacitor's Android project) cannot run on; the first sync fails with "Incompatible Gradle JVM version". Fix once: File, Settings, Build, Execution, Deployment, Build Tools, Gradle, **Gradle JDK**, Download JDK, Version 21, Vendor Eclipse Temurin or JetBrains Runtime, Download, select it, OK, then Sync Project with Gradle Files (the elephant icon). This does not change `JAVA_HOME`.

## Phase 3: The Capacitor project

The web UI stays in one place (`src/main/resources/static/app`); the `mobile` folder holds only the wrapper. How the wrapper works is in [MobileApp.md](MobileApp.md).

- [ ] (done) `mobile/capacitor.config.json` with `appId` (the application ID) and `appName`.
- [ ] (done) A script that copies the web UI into `mobile/www` and sets the server URL (`mobile/scripts/sync-web.mjs`, run by `npm.cmd run sync-web`). The server must allow the app origin `https://localhost` in CORS (and `capacitor://localhost` for iOS). Its page runs on `https://localhost`, so calling a plain `http://` server (JukeANator: a Private Server URL such as a jukebox at home) needs `android:usesCleartextTraffic="true"` in `AndroidManifest.xml` and `"android": { "allowMixedContent": true }` in `capacitor.config.json`. Even then the WebView does not show `http://` images on that page; the JukeANator web UI loads them through `fetch()` instead.
- [ ] (done) Install Capacitor and create the Android project, from the `mobile` folder:

```
npm.cmd install @capacitor/core @capacitor/android @capacitor/ios
npm.cmd install -D @capacitor/cli
npm.cmd run sync-web
npx.cmd cap add android
```

- [ ] (done) Commit `mobile/android` to git (Capacitor's recommendation; icons, permissions and signing settings are edited there). `mobile/www` and `mobile/node_modules` are generated and ignored.
- [ ] (done) **Permissions** in `mobile/android/app/src/main/AndroidManifest.xml`. JukeANator: `ACCESS_FINE_LOCATION` and `ACCESS_COARSE_LOCATION`, foreground only (background location needs a separate Google declaration), with GPS declared optional so devices without it can still install. Plugins such as speech recognition add their own permissions.
- [ ] (done) **App icon and splash screen**: source images in `mobile/assets` (`icon-only.png`, `icon-foreground.png` and `icon-background.png` for the adaptive icon, `splash.png`, `splash-dark.png`), then `npm.cmd run assets -- --android`. Android 12 and later show the icon on the `windowSplashScreenBackground` color (`mobile/android/app/src/main/res/values/styles.xml`) instead of `splash.png`.
- [ ] (done) **Target API level**: `targetSdkVersion` in `mobile/android/variables.gradle` (36 for JukeANator) must meet Google's yearly requirement for new apps and updates.
- [ ] (done) **Version**: `versionCode` (an integer, increased for every upload) and `versionName` (shown to users) in `mobile/android/app/build.gradle`.

## Phase 4: Run the app on a phone

- [ ] (done) From `mobile`: `npm.cmd run android`. This copies the web UI, runs `cap sync`, and opens Android Studio. The first Gradle sync takes several minutes (progress in the bottom status bar).
- [ ] (done) On the phone: Settings, About phone, tap **Build number** seven times; then Settings, System (or directly), Developer options, turn on **USB debugging**. Connect by USB and tap Allow on the phone.
- [ ] (done) In Android Studio, select the phone in the device list and click the green **Run** button. A real phone is better than the emulator on a PC with 8 GB of RAM.
- [ ] (done) The server the app talks to must already have the CORS change deployed; otherwise the app opens but shows no data.
- [ ] After a plugin is added or upgraded (any change to `mobile/package.json`, including one pulled from git): `npm.cmd install` in `mobile`, before the sync below. It must run in `mobile`; in the repository root it fails with "Could not read package.json" (ENOENT).
- [ ] After every web UI or plugin change: `npm.cmd run android` (or `npm.cmd run sync`), then **Sync Project with Gradle Files** in Android Studio, then Run. A Gradle sync alone does not pick up new web files or plugins.

## Phase 4b: Test build on the phone over Wi-Fi (before a release)

A debug build can be built and installed on the test phone from PowerShell, over Wi-Fi, with no USB cable and no Android Studio window. Use it to try a change on the phone before making a Google Play release. `adb` (the Android Debug Bridge) comes with the Android SDK and is not on the PATH: it is `%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe`.

- [ ] (done) **Pair the phone once**: phone and PC on the same Wi-Fi; on the phone, Developer options, turn on **Wireless debugging**, tap it, then **Pair device with pairing code**. On the PC run `adb pair <IP>:<port>` with the address the phone shows, and enter the six-digit code. `adb devices` then lists the phone as `adb-<serial>-<id>._adb-tls-connect._tcp ... device` (JukeANator's S24+: `adb-R5CWC1VRTHP-...`). It usually reconnects on its own after a reboot; if not, turn Wireless debugging off and on.
- [ ] (done) **Copy the web UI** into the Android project, from `mobile`: `npm.cmd run sync`.
- [ ] (done) **Build the debug APK** with JDK 21 for Gradle (Phase 2), from `mobile\android`. The first build takes a few minutes, later ones less than a minute. Output: `mobile\android\app\build\outputs\apk\debug\app-debug.apk`.

```
$env:JAVA_HOME = 'C:\Users\jukeanator\.jdks\jbr-21.0.11'
.\gradlew.bat assembleDebug
```

- [ ] (done) **See which copy is installed**: `adb shell pm list packages -i com.jukeanator.app`. `installer=com.android.vending` means the Google Play version.
- [ ] (done) **Install over the Google Play version**: Google Play signs its copy with the app signing key, so a debug build cannot replace it. Uninstall it first. This erases the app's data on the phone (JukeANator: sign-in, Private Server URL, Biometric Login), so sign in again afterwards.

```
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
& $adb uninstall com.jukeanator.app
& $adb install app\build\outputs\apk\debug\app-debug.apk
```

- [ ] (done) **Install over an earlier debug build**: `adb install -r app\build\outputs\apk\debug\app-debug.apk` replaces it in place and keeps the app's data.
- [ ] **Back to the Google Play version**: `adb uninstall com.jukeanator.app`, then install from Google Play (the opt-in link, Phase 8).
- [ ] **Inspect the debug build** while it runs: `chrome://inspect` in Chrome on the PC, then "inspect" under the app's WebView, for its console, network requests and page. Google Play builds cannot be inspected.

## Phase 5: Google Play developer account

- [ ] (done) Create the owner Google account at https://accounts.google.com/signup with **Use your existing email** (no Gmail mailbox). JukeANator's address is forwarded by the production mail server to the owner's personal inbox.
- [ ] Turn on **2-Step Verification** for it (https://myaccount.google.com/security) and keep the backup codes with the password. (Still open for JukeANator.)
- [ ] (done) Sign up at https://play.google.com/console/signup as an **organization** and pay the 25 USD fee. Answers given for JukeANator:
  - Developer name: JukeANator.
  - Payments profile: created from the Dun and Bradstreet record, so the legal name and address match it.
  - Public contact email and phone. The developer phone, name, address and D-U-N-S number are public.
  - Number of apps, and how they earn money: "Other" (payments for a physical service through Braintree), not "In-app purchases". App category: none of the listed special categories.
  - Any earlier developer account must be declared (JukeANator: an old personal account closed by Google for inactivity in 2024).
- [ ] (done) **Trader status** (EU Digital Services Act): **Trader** for a company that sells anything. The public details are shown to users in the EEA and UK.
- [ ] (done) **Organization website verification**: add the domain as a **Domain property** in Google Search Console (https://search.google.com/search-console) with the owner account, and verify it with the DNS TXT record Google provides (`google-site-verification=...` at the root of the zone; JukeANator's DNS is at Cloudflare, which added it). Never delete that TXT record; removing it removes the verification.
- [ ] (done) **Identity verification**: the organization (JukeANator used the IRS EIN letter) and the owner's personal details and ID. Google approved it the same day.
- [ ] (done) **Phone verification** (Account details, Contact details): the private contact phone and the public developer phone. The contact emails also show as verified.

## Phase 6: Create the app in Play Console

- [ ] (done) Play Console, **Create app**: app name, default language, App (not Game), Free. Accept the declarations (Developer Program Policies, Play App Signing Terms of Service, US export laws).
- [ ] Until the store listing has been reviewed, testers see a temporary name such as "com.jukeanator.app (unreviewed)". That is expected.

## Phase 7: Upload keystore and signed bundle

- [ ] (done) Create the **upload keystore** in Android Studio: Build, Generate Signed App Bundle or APK, Android App Bundle, Next, **Create new** under Key store path. Store it outside the repository (JukeANator: `C:\Users\jukeanator\keystores\jukeanator-upload.jks`), alias `upload`, validity 25 years. **Do not put a comma in any certificate field** (for example the Organization); Android Studio does not escape it and fails with "Failed to create keystore".
- [ ] (done) Back up the keystore (a USB drive or private cloud folder) and store both passwords in a password manager and on paper. Losing it blocks updates until Google support resets the upload key.
- [ ] (done) Build the signed bundle, for every release:
  - In `mobile`: `npm.cmd run sync` (or `npm.cmd run android` if Android Studio is closed).
  - In Android Studio: File, **Sync Project with Gradle Files**.
  - Build, **Generate Signed App Bundle or APK**, Android App Bundle, choose the existing keystore and alias `upload`, Next, click **release** in Build Variants so it is highlighted, Create.
  - Output: `mobile/android/app/release/app-release.aab` (ignored by git).
- [ ] Before every upload after the first, increase `versionCode`. Google Play rejects a bundle whose version code was already used.

## Phase 8: Internal testing release

Internal testing has no Google review and reaches up to 100 testers within minutes.

- [ ] (done) Play Console, the app, Testing, **Internal testing**, **Create new release**.
- [ ] (done) **Play App Signing**: the first time, choose the Google-generated app signing key. The keystore from Phase 7 then serves only as the upload key.
- [ ] (done) Upload `app-release.aab`, give the release a name (for example `1.0`) and release notes, Next, **Save and publish** (or Start rollout to Internal testing).
- [ ] (done) **Testers** tab: create an email list (JukeANator: `JukeANator testers`) with the testers' Google account addresses. Add people later by editing the list; the opt-in link stays the same.
- [ ] (done) **Install on the phone**: first uninstall any copy installed from Android Studio (it is debug-signed, so Google Play cannot update it). Then copy the opt-in link (Internal testing, Testers, Copy link), open it on the phone with the tester's Google account, **Accept invitation**, and install from Google Play.
- [ ] Closed testing (an email list or Google Group, reviewed by Google) is optional for an organization account. It is a useful closer preview of review.

## Phase 9: Testing on a real Android phone

- [ ] (not yet) Sign up, verify email, sign in and out, change password, delete the account.
- [ ] (done for release 1) Native plugins (JukeANator: voice search). Retest after any plugin upgrade before the next upload (JukeANator: speech recognition 8.0.0 is untested on Android; retest before versionCode 3).
- [ ] (not yet) Every permission prompt, allowing and refusing; location features (JukeANator: the geo-fence at and away from a venue).
- [ ] (not yet) Each payment method that will be offered, inside the app's WebView (card entry first). Hide methods that do not work.
- [ ] (not yet) A small and a large phone, the oldest supported Android version (`minSdkVersion`) if a device is available, the system back button, poor network.

## Phase 10: App content declarations (not yet done for JukeANator)

All under Play Console, the app, Policy, **App content**. Details and JukeANator-specific answers are in the detailed checklist, Parts 2, 6 and 7.

- [ ] Privacy policy URL. The policy must match the Data safety answers.
- [ ] **App access**: if sign-in is required, give a demo account and instructions (JukeANator: also a demo location and an unlisted YouTube video of a purchase playing on the jukebox).
- [ ] Ads: whether the app contains ads.
- [ ] **Content rating** (IARC questionnaire): answer honestly (JukeANator: bars and unfiltered music lyrics).
- [ ] **Target audience**: 18 and over keeps the Families policy out of scope.
- [ ] **Data safety** form: each data type collected, whether it is linked to the user, encryption in transit, and how users request deletion.
- [ ] **Account deletion**: the in-app path and a web page outside the app where a user can request deletion.
- [ ] Financial features, government, news and health declarations, as applicable.
- [ ] Add a second user under Users and permissions, so the account does not depend on one person.

## Phase 11: Store listing (not yet done for JukeANator)

- [ ] App name, short description (80 characters), full description (4000 characters).
- [ ] Category (JukeANator: Music and Audio), contact email, website, support URL.
- [ ] App icon 512 x 512, feature graphic 1024 x 500, at least two phone screenshots (the emulator's camera button saves exact-size images; on a phone, `adb exec-out screencap -p > screenshot.png`). The emulator's Extended Controls, Location tab can place the phone at a venue for screenshots.
- [ ] Countries: consider limiting them to where the app is useful.

## Phase 12: Production release (not yet done for JukeANator)

- [ ] Production server ready for the version being released.
- [ ] **Promote release** from Internal (or Closed) testing to Production. The same bundle moves forward; no re-upload.
- [ ] Use a **staged rollout** (for example 20 percent first), and raise it over the following days if crashes and reviews look fine.
- [ ] The first Production release goes through Google's review. If rejected, appeal from the Policy status page (JukeANator: payments for a physical service; native features beyond a website). Google's appeals are slower than Apple's; allow time.
- [ ] After approval: finish the rollout, then put the Google Play URL where users will find it (JukeANator: `mobile-app.android-store-url` in the production `application.yml`, then restart). Watch Android vitals and reviews for the first days.

## Every later release

- [ ] Change the web UI or plugins. If `mobile/package.json` changed, run `npm.cmd install` in `mobile` first. Then `npm.cmd run sync` in `mobile` and Sync Project with Gradle Files.
- [ ] Increase `versionCode` (and `versionName` as wanted) in `mobile/android/app/build.gradle`.
- [ ] Test on the phone with a debug build (Phase 4b, or Run from Android Studio), especially after a plugin upgrade.
- [ ] Build the signed bundle (Phase 7) and upload it to Internal testing; test the Play install; then promote.
- [ ] Revisit Data safety and permissions for any new data or permission.
- [ ] The same sync updates `mobile/ios`; commit those changes too, so the next iPhone build has the same web UI.
- [ ] Web UI changes reach app users only through a new build, because the UI is bundled in the app.

## Yearly and occasional maintenance

- [ ] Google raises the required target API level every year; update `targetSdkVersion` (and Capacitor if needed) before the deadline, or updates are blocked.
- [ ] Keep the Search Console TXT record in DNS.
- [ ] Keep backups of the upload keystore and its passwords.
- [ ] Sign in to Play Console regularly and keep the account active; Google closes inactive developer accounts, and a closed account cannot be reopened.

## Lessons learned

- Android Studio's bundled JDK 25 breaks the Gradle sync; use a downloaded JDK 21 for Gradle only.
- A comma in a keystore certificate field makes keystore creation fail.
- Uninstall the Android Studio (debug) copy before installing the Play test release on the same phone, and the Play copy before installing a debug build: the two are signed with different keys.
- `npm run sync` alone is not enough for Android Studio; run Sync Project with Gradle Files too.
- A new or upgraded plugin in `mobile/package.json` needs `npm.cmd install` in `mobile` before the sync, and every npm command here runs in `mobile`, not the repository root. Use `npm.cmd run sync`, not `cap sync` alone, which skips copying the web UI.
- An organization developer account avoids the 12 testers for 14 days rule.
