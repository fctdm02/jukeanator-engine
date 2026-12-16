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

## Day-to-day Workflow for Deploying New Builds to Google Play/Apple App Store

Follow these steps for every new test build of the mobile app. The web UI is bundled inside the app, so patrons and testers get a web UI change only through a new build. Do **Before either platform** first, then the **Android** and **iOS** steps, in either order.

Where a step on a web page mixes things to do with things to leave alone, it starts with **ACTION:** (do something) or **NO ACTION:** (only describes what you will see; change nothing). Do only what a step says; leave anything else on the page as it is.

### Before either platform

Do steps 1 to 5 in order, every time. Then continue with **Android** and **iOS**.

#### 1. Deploy to production

Skip this step only if neither the web UI nor the server changed since the last deploy. In PowerShell:

```
cd C:\dev-wks\projects\jukeanator-engine
mvnw clean deploy -Pprod,skip-tests,skip-publish-war
```

Then open https://www.jukeanator.com/app/ and check that it loads. The deploy also adds 1 to the UI version (the last part of `1.0.0.N` in `src/main/resources/static/app/js/version.js`); step 3 copies that number into the apps, which is why this step comes first. More detail: "Deploying to the Production Server" in README.md.

#### 2. Increase the app version numbers

In PowerShell:

```
cd C:\dev-wks\projects\jukeanator-engine\mobile
npm.cmd run new-version
```

It raises the last part of the app version by 1 (for example 1.0.4 becomes 1.0.5) and the Android `versionCode` by 1, and prints each change. To choose the number yourself, for example for a bigger release, add it: `npm.cmd run new-version 1.1.0`. Edit no files by hand in this step.

If it prints "already changed since the last commit... Nothing done", the versions were already raised for this release; continue with step 3.

What it changes, for reference: `versionCode` and `versionName` in `mobile/android/app/build.gradle`, and both `MARKETING_VERSION` lines in `mobile/ios/App/App.xcodeproj/project.pbxproj`, so both apps get the same version. It does not change the iOS build number (Codemagic sets it) or the UI version in `version.js` (step 1 sets it). The script is `mobile/scripts/new-version.mjs`.

#### 3. Copy the web UI into both apps

In PowerShell:

```
cd C:\dev-wks\projects\jukeanator-engine\mobile
npm.cmd install
npm.cmd run sync
```

`npm.cmd install` installs the plugins listed in `mobile/package.json`; when nothing changed it does nothing, so always run it. `npm.cmd run sync` copies the web UI into `mobile/android` and `mobile/ios`. Run both from the `mobile` folder: in the repository root they fail with "Could not read package.json" (ENOENT).

#### 4. Check the sync output

Near the end, `npm.cmd run sync` prints "Found N Capacitor plugins for android" and "Found N Capacitor plugins for ios", each followed by a list. Both lists must show the same plugins (as of 2026-12-16, four: `@capacitor-community/speech-recognition`, `@capacitor/app`, `@capacitor/preferences` and `@capgo/capacitor-native-biometric`). If the output says a plugin "does not have a Package.swift", stop: that plugin would be left out of the iPhone app without any other error.

These lists show only plugins installed from npm. The app also has one plugin of its own, `StreamPlayer` (Stream to Device's native player, added 2026-12-15), which is not listed and needs no npm package: its code is in `mobile/android/app/src/main/java/com/jukeanator/app/streamplayer` and `mobile/ios/App/App/StreamPlayerPlugin.swift`, and it is registered in `MainActivity.java` and `JukeANatorBridgeViewController.swift`. The sync does not change these files.

#### 5. Commit and push

Commit everything that changed and push to `main`. This includes `version.js` from step 1, the version numbers from step 2, and the files the sync changed in `mobile/android` and `mobile/ios`. Codemagic builds the iPhone app from what is pushed to `main`. Replace the message with what this release contains:

```
cd C:\dev-wks\projects\jukeanator-engine
git add -A
git commit -m "Mobile app release 1.0.4"
git push
```

Do not deploy again here: a deploy raises the UI version in `version.js`, and the apps synced in step 3 would then show a different number from the website.

#### Notes (no action needed)

- `npm.cmd install` may end with "N vulnerabilities" and suggest `npm audit fix`. Ignore it during a release. As of 2026-12-08 the warnings (`cross-spawn`, `minimatch`, `tar`) are all in the Capacitor command-line tools that run on this PC, not in the apps: `npm.cmd audit --omit=dev` in the `mobile` folder, which checks only what the apps use, reports 0 vulnerabilities. If that command ever reports a vulnerability, look into it before releasing, because it would be in the apps. To clear the warnings, run `npm.cmd audit fix` in the `mobile` folder separately, not in the middle of a release, because it changes `mobile/package-lock.json`.

- To build against a server other than production (for example a test server), use this instead of `npm.cmd run sync` in step 3: `$env:JUKEANATOR_API_BASE_URL = 'https://test.example.com'; npm.cmd run sync`
- After a plugin change, test the build on the Android phone before uploading (see "Run on an Android phone over USB" below).
- To check which build is installed on a phone, open My Account (signed in). The Help row shows the UI version and the store version, for example "Help (1.0.0.5 · app 1.0.2 build 4)". The store version and build must match what Play Console or TestFlight lists for the release (for example `4 (1.0.2)` or `1.0.2 (4)`). The website shows only the UI version. Builds made before 2026-12-08 show plain "Help".

### Android

Android builds are made locally in Android Studio and uploaded to Google Play by hand.

#### 1. Open the project in Android Studio

1. Open Android Studio on the `mobile/android` project. If it is closed, `npm.cmd run android` in the `mobile` folder does the same sync as `npm.cmd run sync` and then opens it.
2. Choose **File, Sync Project with Gradle Files** (the elephant icon at the top right). It takes about a minute; while it runs, the bottom status bar shows a progress bar, which disappears when it is done. Without it, Android Studio may build the old web files or plugins.
3. Check that the sync succeeded: open **View, Tool Windows, Build** and select the **Sync** tab. Its top line should have a green check and say the sync finished (with the time); a red mark means it failed, and the lines below say why. Also, the **Android** project tree at the left should list one `capacitor-...` module per plugin (as of 2026-12-08: `capacitor-app`, `capacitor-community-speech-recognition` and `capacitor-preferences`, plus `capacitor-android` and `capacitor-cordova-android-plugins`).
4. Ignore pop-ups such as "Project update recommended" (Android Gradle plugin upgrade) or "Migrate to Gradle Daemon toolchain" during a release; click their close button or leave them. Such upgrades change the build and belong in a separate change, tested on their own.

#### 2. Build the signed bundle

1. Choose **Build, Generate Signed App Bundle or APK...** (in newer versions **Build, Generate Signed App Bundle / APK**).
2. Select **Android App Bundle** (not APK) and click **Next**.
3. On the key store page:
   - **Key store path:** click **Choose existing...** and select `C:\Users\jukeanator\keystores\jukeanator-upload.jks`.
   - **Key store password** and **Key password:** from the password manager.
   - **Key alias:** `upload` (use the folder icon to pick it if it is empty).
   - **Remember passwords** can be ticked to save typing next time.
   - Click **Next**.
4. On the build variant page, click **release** so it is highlighted (if nothing is highlighted, nothing is built), leave the destination folder as suggested (`mobile\android\app`), and click **Create**.
5. Wait for the build (a minute or two; progress in the bottom status bar). A notification says the bundle was generated, with a **locate** link. The file is `mobile\android\app\release\app-release.aab` (ignored by git).

#### 3. Upload it to Internal testing in Play Console

1. Open play.google.com/console and sign in as tom.myers@jukeanator.com, which owns the developer account.
2. Select the **JukeANator** app.
3. In the left menu, click **Test and release** to expand it, then **Testing** to expand it, then **Internal testing**. The page may open on the **Testers** tab (the tester email list); that is the right page. If the window is narrow, the left menu covers part of the page; collapse it with the panel icon next to "Google Play Console" at the top left.
4. Click the blue **Create new release** button at the top right of the page.
5. **ACTION: upload the bundle.** On the **Create internal testing release** page, under **App bundles**, click **Upload** and choose `mobile\android\app\release\app-release.aab`.
6. **ACTION: check the version.** When the upload finishes, the file name appears under the upload box with a table below it. Its **Version** column must show the new `versionCode` and, in brackets, the new `versionName` (for example `4 (1.0.4)`). If Play instead shows an error that the version code has already been used, run `npm.cmd run new-version -- --force` in the `mobile` folder (it raises the versions once more), then `npm.cmd run sync`, rebuild the bundle and upload it again.
7. **NO ACTION: Previous release.** Below the upload is a **Previous release** section. **Included** is empty, and **Not included** lists the previous bundle (for example `3 (1.0.1)`) with an **Include** link. Leave it as it is and scroll down; testers then get only the new version.
8. **NO ACTION: Release name.** Play fills it in with the version (for example `4 (1.0.4)`). Leave it.
9. **ACTION: write the release notes.** The **Release notes** box contains three lines:
   - `<en-US>`
   - `Enter or paste your release notes for en-US here`
   - `</en-US>`

   Select only the middle line and type over it with a short list of what changed or what testers should try, one sentence each, for example: Back button returns to the previous screen. My Account shows the app version under Help. Leave the first and last lines exactly as they are: they tell Play the language. Testers see these notes in the Play Store.
10. **ACTION: click Next** (bottom right). Warnings about a missing deobfuscation file or native debug symbols are normal for this app; no action.
11. **ACTION: publish.** On the **Preview and confirm** page, click **Save and publish** (older consoles: **Start rollout to Internal testing**, then **Rollout**).

Internal testing has no Google review, so the update usually reaches testers within minutes.

**ACTION: tell the internal testers.** Android testers get test builds through the normal Google Play Store app, as an update of JukeANator (there is no separate testing app like TestFlight). Play installs updates by itself eventually, depending on the phone's auto-update setting, which can take hours or days, so ask testers to update by hand. Send each tester a message like the one below. Replace the version number, and replace the numbered list with this release's release notes (step 3, item 9); keep the last point.

> A new JukeANator test version (1.0.4) is ready. On your Android phone, open the Play Store app, tap your profile picture (top right), then Manage apps & device, then Updates available, and tap Update next to JukeANator. If JukeANator is not listed there yet, search the Play Store for JukeANator, open it and tap Update; if it only says Open, wait a few minutes and try again. If it still only says Open, uninstall JukeANator, open the invitation link I sent you the first time, and tap Install there (you will need to sign in again). Then please check:
> 1. The phone's Back button (the "<" at the bottom of the screen, or the back swipe) on View Queue returns to the home screen instead of closing the app.
> 2. Under the account icon, My Account, the Help line shows (1.0.0.2 · app 1.0.4 build 4).
> 3. Everything else works as before: searching, voice search, queueing a song.
>
> Tell me if anything looks wrong, with a screenshot if you can.

The same steps update the owner's own phone. If the Play Store keeps offering no update after about 15 minutes, close the Play Store app completely (swipe it away in the recent apps list) and open it again; Play checks for updates when it starts. If it still offers none (this happened on 2026-12-08 with 4 (1.0.4)), uninstall JukeANator, open the internal testing opt-in link (Play Console, **Internal testing**, **Testers** tab, **Copy link**) on the phone and tap **Install** there: that always installs the newest test release. Uninstalling removes the app's data, so sign in again afterwards. On a phone that has a copy of the app installed from Android Studio, uninstall it first: the Play Store cannot update it, because the two are signed with different keys (see "Testers" below).

#### 4. Testers

- Testers are managed under **Internal testing, Testers**, on the "JukeANator testers" email list. Add each tester's Google account email there (up to 100).
- New testers sign up on the page in "Tester sign-up page and tester pages" below; it collects their Google account email and links to the Android tester page and the testing guide.
- Send new testers the **opt-in link** from the same page. Each tester opens it once, accepts, then installs the app from Google Play. Existing testers get the update through the Play Store.
- Until the store listing is reviewed, testers see the temporary name "com.jukeanator.app (unreviewed)". That is expected.
- On a phone that has the Android Studio copy of the app, uninstall it before installing the Play test release; the two are signed with different keys.

### iOS

No Mac is needed: Codemagic builds, signs and uploads the iPhone app from what is pushed to `main` (see "iOS builds with Codemagic" below for the one-time setup). The `npm run ios` script opens Xcode and works only on a Mac, so it is not part of this workflow.

The **iOS TestFlight** workflow is also the one for App Store releases: every build uploaded to App Store Connect appears in TestFlight first, and an App Store release is made by choosing one of those already-tested builds in App Store Connect and submitting it for App Review (see [apple-appstore-submission-checklist.md](apple-appstore-submission-checklist.md)). There is no separate App Store build.

For every release, only steps 1 and 2 are needed, followed by a message to the testers (at the end of step 2). Internal testers get the build automatically. External testers need step 4's "Every build" part, but only once the external group is in use.

#### 1. Start the build in Codemagic

1. **NO ACTION: check first.** **Before either platform** must be done, including step 5 (commit and push): Codemagic builds the pushed code, not this PC's working copy.
2. **ACTION:** open codemagic.io, sign in, and click the **jukeanator-engine** app in the Applications list.
3. **ACTION:** click the **Start new build** button at the top right of the page. A dialog opens with two drop-down boxes and its own **Start new build** button at the bottom. Do not click that button yet.
4. **ACTION: choose the branch.** The branch drop-down should show **main**. If it shows anything else, click it and pick **main**.
5. **ACTION: choose the workflow.** Change **Select file workflow** from **iOS compile check (unsigned)** to **iOS TestFlight** (if needed). The compile check only tests that the code compiles; it uploads nothing to Apple.
6. **ACTION:** now click the **Start new build** button at the bottom of the dialog.
7. **NO ACTION: wait.** The build may wait in a queue for a few minutes on the free plan, then runs these steps (each can be clicked to watch its log):
   - **Install npm dependencies** installs the plugins from the committed `mobile/package-lock.json`.
   - **Copy the web UI and sync Capacitor** copies the pushed web UI into the app. Its log lists the plugins, as in step 4 of Before either platform.
   - **Apply signing profiles.**
   - **Set the build number** prints `Build number: N`, one more than the newest build in TestFlight. Note N.
   - **Build the signed .ipa** usually takes 5 to 15 minutes.
   - **Publishing** uploads the build to App Store Connect.
8. **ACTION: check the result.** A green check means the upload succeeded. If a step shows a red mark instead, click it to read the error; the `.ipa` and the Xcode logs are under **Artifacts**.
9. **ACTION: check it was the right workflow.** Under **Build overview**, **Workflow** must say **iOS TestFlight**, and the steps must include **Build the signed .ipa**, with **Publishing** taking about a minute. If it says **iOS compile check (unsigned)** (steps "Build for the iOS Simulator without signing", **Publishing** a few seconds), nothing was sent to Apple even though the build is green (happened 2026-12-11): start again from item 3 and pick **iOS TestFlight**.

#### 2. Wait for Apple to process the build

1. **ACTION:** open appstoreconnect.apple.com, then **Apps, JukeANator, TestFlight**.
2. **NO ACTION: wait.** The new build appears under **iOS Builds** as version (build number), for example **1.0.4 (3)**: the version from step 2 of Before either platform, and the build number N from step 1. It shows **Processing** for 10 to 30 minutes; Apple emails when it is done. Then it shows **Ready to Submit** or **Testing**, and the internal testers get it automatically.
3. **ACTION, only if it shows Missing Compliance:** click it and answer the encryption question (the app uses only standard HTTPS). `Info.plist` already declares this (`ITSAppUsesNonExemptEncryption`), so it normally does not appear.
4. **ACTION: check that the internal group has the build.** On the **iOS Builds** page, click the new build number (the blue number, for example **4**, under **Version 1.0.4**). The build's page opens on its **Test Information** tab. Under **Group**, **JukeANator testers** (Internal) must be listed; **Save** at the top right is greyed out when nothing needs saving. Automatic distribution normally adds the group by itself. If **Group (0)** shows instead, click the blue **+** next to **Group**, tick **JukeANator testers**, add it, and click **Save**.
   - **NO ACTION: the group's Builds list can lag.** **INTERNAL TESTING, JukeANator testers, Builds** tab may go on listing only the older builds for several minutes after the build's page already shows the group (seen 2026-12-11 with 1.0.5 (4)). Trust the build's page; the list catches up after a while.
   - **Optional: What to Test.** On the same page, the **What to Test** box shows testers a note next to the build in TestFlight. Type the same points as the tester message below and click **Save**.

**The iOS release is done once step 2 shows the new build as Testing** in TestFlight, **INTERNAL TESTING, JukeANator testers**, **Builds** tab: the internal testers can install it from the TestFlight app. Older builds listed there (also "Testing") can be left alone; TestFlight installs the newest. The next thing to do is to install the build on an iPhone and test it. Steps 3 and 4 below are not part of a release.

**ACTION: tell the internal testers.** TestFlight notifies testers of a new build, but it installs only when they tap **Update** (unless they turned on **Automatic Updates** for JukeANator in TestFlight). Send each internal tester a message like the one below. Replace the version and build numbers, and replace the numbered list with what changed in this release (the same points as the Android release notes); keep the last point.

> A new JukeANator test version (1.0.4) is ready. On your iPhone, open the TestFlight app, tap JukeANator, and tap Update (if it says Open, you already have it). Then please check:
> 1. The top of the home screen (the venue name and the account icon) and the back arrow on View Queue are no longer hidden behind the phone's clock and battery icons.
> 2. Under the account icon, My Account, the Help line shows (1.0.0.2 · app 1.0.4 build 3).
> 3. Everything else works as before: searching, voice search, queueing a song.
>
> Tell me if anything looks wrong, or send a screenshot from TestFlight. Tip: in TestFlight, on the JukeANator page, you can turn on Automatic Updates so future versions install by themselves.

Testers who do not update keep the previous build until it expires (90 days after its upload). To see who has updated, open **JukeANator testers**, **Testers** tab: the status changes to **Installed** with the new version and build, for example **Installed 1.0.4 (3)**.

#### 3. Internal testers (read only when adding a new internal tester)

TestFlight has two kinds of tester: internal (this step) and external (step 4). TestFlight shows each build as version (build number), for example **1.0.1 (2)**: the `MARKETING_VERSION` and the build number Codemagic set.

**Which App Store Connect screen does what.** Adding testers is spread over several screens that look alike:

- **TestFlight, Builds, iOS** (left menu): every uploaded build, grouped by version, with its status. **Ready to Submit** means the build is available to the internal group but has not been submitted for external review; it is not an error. **Testing** means testers can install it. **Expired** builds no longer open.
- **TestFlight, INTERNAL TESTING, JukeANator testers**: the internal group. Its **Testers** tab lists each tester with the installed build and device; its **+** opens an **Add Testers to the Group** dialog that lists only existing team members, with no field for a new email address.
- **Users and Access** (top menu, outside TestFlight): the App Store Connect team. A new internal tester is added here first, never in TestFlight.
- **TestFlight, EXTERNAL TESTING, JukeANator beta**: the external group. While it has no builds and no testers it shows no tabs, only a "To start testing with external testers" box with **Add Builds** and **Invite Testers** links; after that it has **Testers**, **Builds** and **Settings** tabs.
- **TestFlight, Additional, Test Information**: the app description and reviewer details for external testing. If it was never saved, the same form opens as a **Test Information** dialog in the middle of **Add Builds** for an external group (with **Previous**, **Cancel** and **Next** buttons); **Next** stays greyed out until the required fields are filled in.

**How internal testing works**

- Internal testers are members of the App Store Connect team (Users and Access), up to 100, in the **JukeANator testers** group. They need no review: a build is available to them as soon as processing finishes, and Apple emails "JukeANator 1.0.1 (2) for iOS is now available to test".
- The workflow uploads with `submit_to_testflight: false`; the internal group still gets each new build automatically when **automatic distribution** is on for that group. If it is off, open the group's **Builds** tab, click **+** and add the build.
- Testers get the update in the TestFlight app, which installs the newest build by default. Older builds stay installable on purpose under **Previous Builds** until they expire. To retire an old build early, click it and choose **Expire Build** (cannot be undone).
- The group's **Testers** tab shows, for each tester, which build is installed and on which device.
- Use internal testing only for trusted people: each internal tester gets a (limited) login to the App Store Connect team. Everyone else goes through external testing (step 4).
- A TestFlight invitation email can be accepted on any iPhone, with that phone's own Apple ID, and the installs are then recorded under the invited email. This is not a way to share the app: everyone outside the App Store Connect team goes through external testing.
- Every TestFlight build expires 90 days after upload and then no longer opens, so upload a new build at least every 90 days while testing continues. Expiring a build early also stops it opening on phones that still have it, until they update in TestFlight.

**Inviting an internal tester.** The **+** on the group's **Testers** tab only lists people who are already team members; it has no field for a new email address. Add the person to the team first.

Internal testing needs two separate acceptances by the tester, with a step by the account owner in between:

- **First acceptance, joining the team:** the owner invites the person in **Users and Access** (steps 1 to 6 below), and the person accepts the App Store Connect team invitation email. Until they accept, they are not listed in the TestFlight **Add Testers** dialog, so they cannot be added as a tester yet. Ask them to tell you when they have accepted, and to check their spam folder if the email does not arrive.
- **Owner's step:** add the person to **JukeANator testers** in TestFlight (step 7). This sends the TestFlight invitation at once.
- **Second acceptance, joining the test:** the person accepts the TestFlight invitation on their iPhone and installs the app (step 8).

Apple designed internal testing for a company's own staff, who already belong to the team. For anyone else, external testing (step 4) is simpler for the tester: one TestFlight invitation (or the public link), no team invitation and no App Store Connect access, at the cost of a Beta App Review for each version.

The steps:

1. In App Store Connect, open **Users and Access** (top menu, or the link in the Add Testers dialog).
2. On the **People** tab, click the blue **+** (above the user list). A **New User** dialog opens. Enter the person's first name, last name and email. Use the email address of the Apple Account signed in on their iPhone, so they accept the invitation with the same account they use in TestFlight.
3. **Roles:** tick exactly one box, **Customer Support** (**Next** stays greyed out until a role is ticked). Roles decide what the person can see and change in App Store Connect; any role can be an internal tester, so pick the one that grants the least. Customer Support can read and reply to App Store customer reviews and cannot change the app, its builds, prices, payments or the team. Leave **Admin**, **Finance**, **Sales**, **Developer**, **App Manager** and **Marketing** unticked: they grant access to builds and certificates, the app's listing and pricing, sales figures or banking and tax details.
4. **Additional Resources:** leave every box unticked. These are extra permissions on top of the role (sales and finance reports, signing certificates and profiles, creating new apps, API keys) that a tester never needs. Some boxes are greyed out until a role is ticked; that is normal.
5. Click **Next**. An **App Access For** (person's name) dialog lists the account's apps with checkboxes. JukeANator is the only app and is already ticked, so nothing needs to change; if more apps are ever added, tick only **JukeANator**, so the person sees no other app on the account.
6. Click **Invite**. Apple emails the person an invitation to join the team (this is not yet the TestFlight invitation). They open it and accept it, signing in with their Apple Account. Until then, **Users and Access** shows them as invited, and they may not be listed in the Add Testers dialog yet.
7. In TestFlight, open **JukeANator testers**, then the **Testers** tab, click **+**. In the **Add Testers to the Group** dialog, tick the person's email and click **Add**. They now appear in the group's tester list.
8. Apple sends a second email, the TestFlight invitation. On the iPhone the person installs the free **TestFlight** app from the App Store, taps **View in TestFlight** in the email (or enters the redeem code from the email in TestFlight), and taps **Install** for JukeANator. TestFlight installs the newest build.
9. Check the group's **Testers** tab: the person's status changes from invited to **Installed** with the build number, for example **Installed 1.0.1 (2)**.

**What the tester sees.** The tester's side is confusing, because the team invitation goes through Apple's developer website, which is built for developers and mentions the paid Apple Developer Program. One tester enrolled in the program by mistake and then believed she had been charged 99 USD; the membership and fee she saw were the account owner's (Digital Jukebox Technologies), not hers. Send new internal testers the message below before inviting them, and walk them through it.

First email, the team invitation (from Apple, about joining Digital Jukebox Technologies, L.L.C. in App Store Connect):

- Opening the link leads to an Apple sign-in page. The tester signs in with the Apple Account they use on their iPhone. They should not create a new Apple Account if they already have one.
- Apple may show account setup pages, for example "personalize your experience": name, country or region, language, and Apple's terms. Filling these in and agreeing to the terms is free. Marketing email options can be declined.
- Apple's pages may offer to join or enroll in the **Apple Developer Program**, or show membership details and the 99 USD annual fee. The tester must not enroll: joining a team as a tester needs no membership and no payment. A membership or fee shown for Digital Jukebox Technologies is the account owner's own paid membership, which covers the whole team.
- When the invitation is accepted, App Store Connect opens (with almost nothing in it for a Customer Support user), or a page says the tester has joined the team. The tester does not need App Store Connect for anything after that and can close it. The owner then adds them in TestFlight (step 7 above).

Second email, the TestFlight invitation (from TestFlight, "invited you to test JukeANator"):

- It arrives a few minutes after the owner adds the tester to the group; check the spam folder (AOL and Yahoo often file it there). It has a **View in TestFlight** button and a redeem code.
- On the iPhone, tap **View in TestFlight**. If it does not open, install TestFlight from the App Store, tap **Redeem** in TestFlight and enter the code.
- Tap **Accept**, then **Install**. JukeANator installs to the home screen like any app. TestFlight and the app are free; nothing in this step asks for payment.
- On first launch the app asks for location (used to confirm the patron is at the venue when queueing a song) and the microphone (voice search). Then the tester signs in with a JukeANator patron account, or registers one and opens the verification email first.
- From then on, TestFlight offers each new build as an update. A build stops opening after 90 days, or earlier if the owner expires it, until the tester updates.

If a tester believes they were charged, they can check in a few minutes:

- developer.apple.com/account, **Membership details**: "Apple Developer" or no membership means the free account only and no payment. "Apple Developer Program" with an expiration date a year away means a membership was bought.
- iPhone **Settings**, their name, **Media and Purchases**, **View Account**, **Purchase History**, or reportaproblem.apple.com: a purchase in the Apple Developer app is listed there as Apple Developer Program, 99 USD.
- Their email, including spam: a paid enrollment always sends a receipt or order confirmation with an order number.

No membership, no purchase and no receipt means nothing was charged; an unfinished enrollment expires on its own. If a charge does appear, they request a refund at developer.apple.com/contact (**Membership and Account**) or reportaproblem.apple.com, stating that it was made by mistake while accepting a team invitation, and should do so promptly.

Short message to send new internal testers before inviting them (adapt as needed). The sign-up page in "Tester sign-up page and tester pages" below replaces it: it collects their Apple Account email and links to the iPhone tester page, which covers all of the above for the tester, and to the testing guide.

> You will get two emails from Apple. The first invites you to join Digital Jukebox Technologies in App Store Connect: open it, sign in with the Apple Account you use on your iPhone, fill in any setup pages and accept. Do not enroll in the Apple Developer Program and do not pay anything; you do not need it, and any membership or 99 USD fee you see is mine, not yours. Tell me when you have accepted. The second email comes from TestFlight a few minutes after I add you: open it on your iPhone, tap View in TestFlight, then Accept and Install. Check your spam folder for both.

To remove an internal tester, remove them from the group; to also end their App Store Connect access, remove them under **Users and Access**.

#### 4. External testers (only once the external group is in use)

External testers can be anyone with an iPhone; they install through a **Public Link** or an email invitation. Builds for them need Apple's Beta App Review.

**Before the first submission, prepare a demo account.** Register a dedicated patron account on production (www.jukeanator.com), not a personal or admin account, and activate it from the verification email. Optionally give it a few credits so the reviewer does not need to buy credits. Keep its password in the password manager.

**One-time: Test Information**

1. In TestFlight, in the left menu under **Additional**, click **Test Information**. (If this was skipped, the same fields appear as a **Test Information** dialog during **Add Builds** for the external group; fill them in there the same way.)
2. Under **Beta App Information**, fill in:
   - **Beta App Description**, for example: JukeANator lets patrons browse a venue's jukebox library, buy credits, and queue songs from their phone.
   - **Feedback Email**, for example tom.myers@jukeanator.com.
   - **Marketing URL:** `https://www.jukeanator.com`.
   - **Privacy Policy URL:** `https://www.jukeanator.com/privacy_policy.html` (required for external testing).
3. Under **Beta App Review Information**, fill in the contact name, phone and email, tick **Sign-in required**, and enter the demo account's email and password.
4. In **Review Notes**, explain the geo-fence, or the reviewer may report that songs cannot be queued. For example: Patrons sign in, browse the music library, buy credits and queue songs to a jukebox at a venue. Adding songs to a venue's queue requires the phone to be physically at that venue (location check), so outside a venue the reviewer can browse, search (including voice search) and manage the account, but queueing is refused. The app stays signed in after it is closed.
5. Click **Save**.

**One-time: create the external group**

1. Click the blue **+** next to **EXTERNAL TESTING**, name the group (for example **JukeANator beta**) and click **Create**.

**Every build: add it and submit it for review**

1. Open the external group. While it is still empty, it shows no tabs, only a "To start testing with external testers" box: click **Add Builds** there. Once the group has a build, it has **Testers**, **Builds** and **Settings** tabs: open **Builds** and click **+**. Select the new build and click **Next**.
2. Fill in **What to Test**, which testers see in TestFlight, for example: Sign in once; the app should keep you signed in after closing it. Sign out and check that your email is remembered on the login screen.
3. Click **Submit for Review**. The build shows **Waiting for Review**, then **In Review**, then **Approved** or **Rejected** (with Apple's reasons); Apple emails each change. The first review typically takes about a day. Later builds of the same version are often approved within hours or automatically; a new version gets a short review.

**After approval: invite testers** (in the group's **Testers** tab, or the **Invite Testers** link while the group has no testers)

Unlike internal testers, external testers are added directly by email in TestFlight; they are never added under **Users and Access** and get no App Store Connect access. Testers can be added before approval, but they receive nothing to install until the build is approved.

- **Public Link:** click **Enable Public Link**, optionally set a tester limit, and share the link. Anyone who opens it on an iPhone installs the free **TestFlight** app, then the JukeANator app. This is the simplest way to reach patrons and friends.
- **By email:** click **+**, choose **Add New Testers**, and enter each tester's email and name; each gets a TestFlight invitation email, and installs as in step 8 of "Inviting an internal tester". **Add Existing Testers** lists only people who are already testers in another group.

Existing external testers get each later approved build as an update in TestFlight.

Testers (internal and external) can send screenshots and comments from inside TestFlight; they appear under **Feedback** in the TestFlight left menu in App Store Connect.

## Tester sign-up page and tester pages

Four pages on the website sign up new testers and explain the invitations and the testing. They are linked from nothing on the site (not from index.html or the nav menus) and carry `noindex,nofollow`, so testers only reach them through the sign-up page link you send. Keep them private: no `<link rel="canonical">` tag, no sitemap.xml entry, and no robots.txt `Disallow` (Google must be able to crawl a page to see its noindex). The three guide pages were added and deployed on 2026-12-09; the sign-up page replaced the per-platform invitation emails the same day.

- [mobile_app_testing.html](../src/main/resources/static/mobile_app_testing.html), at https://www.jukeanator.com/mobile_app_testing.html: the starting page. It tells the tester to use the email registered on their phone (the Apple Account on an iPhone, the Play Store's Google account on Android), then asks for first name, last name, email address and phone type (iPhone or Android, neither selected at first). Choosing a phone type shows that platform's what-to-expect text, a link to the platform page below, and a link to the testing guide. Submitting the form sends the sign-up to you by email (see "Sign-ups" below).
- [mobile_testers_ios.html](../src/main/resources/static/mobile_testers_ios.html), at https://www.jukeanator.com/mobile_testers_ios.html: the two Apple emails for an internal tester (the App Store Connect team invitation, then the TestFlight invitation), with a warning not to enroll in the Apple Developer Program, first launch, updates, and how to check whether they were charged. It covers internal testing only; add an external-tester section if the external group (iOS step 4) comes into use.
- [mobile_testers_android.html](../src/main/resources/static/mobile_testers_android.html), at https://www.jukeanator.com/mobile_testers_android.html: which Google account email to sign up with, the opt-in link, installing from Google Play, the temporary "(unreviewed)" name, and updates.
- [mobile_testing_guide.html](../src/main/resources/static/mobile_testing_guide.html), at https://www.jukeanator.com/mobile_testing_guide.html: a checklist for both platforms with an expected result for each step. Its sections: signed out (browse, search, voice search, no queueing), Hot Here and View All, Create Account and email verification, Add Funds with the Braintree sandbox card, queueing songs, View Queue (Move Song Up, Move Song Down, Remove Song), My Favorites, playlists, My Account, and Log Out and login.

Keep the pages in step with the app: they use the app's own labels (for example **Select Payment Method**, **Move Song Up**, **Add to a Playlist**), so a renamed button or a changed flow in `app.js` needs the guide updated too.

**Before testers start.** Testers queue songs from wherever they are, so the test location, Rock On Third, must not be geo-fenced. The flag is set on the slave (the jukebox in the basement), in the JFC/Swing Admin Panel, **Location** dialog, **Geo-fenced** box. The slave sends it to the master on every connect, so a change made directly in the production database is overwritten; change it only on the slave. It was turned off on 2026-12-09. Tick it again before that slave replaces the standalone jukebox at the real Rock On Third.

**Payments.** The guide tells testers to use the Braintree sandbox test card 4111 1111 1111 1111, any future expiry date (12 / 30), security code 123 and postal code 12345, and says no real money is involved. That is true only while production uses the Braintree sandbox. Before switching production to live Braintree, take the test card out of the guide and change its "No real money is involved" note. In the sandbox, security codes such as 200, 201 and 301 are declined on purpose, which is why the guide gives 123.

**Sign-ups.** Submitting the form posts to `POST /api/mobile-testers/signup` (master mode only, `MobileTesterSignupController`), which emails the sign-up to `license-server.feedback-recipients` (support@jukeanator.com). The subject reads "JukeANator mobile tester sign-up: First Last (iPhone or Android)"; the body has the name, email, phone type, time and the visitor's IP address, plus the next step, and Reply-To is the tester's address, so replying writes to the tester. On receipt:

- iPhone: invite the address in App Store Connect, **Users and Access** (see "Inviting an internal tester"). The tester emails support@ once they have accepted; then add them to the TestFlight group.
- Android: add the address to the Play Console **Internal testing** tester list, then email the tester the opt-in link (Play Console, **Internal testing**, **Testers** tab, **Copy link**; see Android step 4, "Testers").

The old website contact form was removed because bot spam relayed through support@ hurt the server's mail reputation, which receipts depend on, so this endpoint is guarded: it emails only our own recipients and never the address typed into the form; a hidden honeypot field makes bot posts succeed silently without sending anything; and it accepts at most 5 sign-ups per IP address per hour and 100 per day overall (HTTP 429 beyond that, and the page tells the visitor to email support@ instead). The limits are kept in memory and reset when the application restarts.

All tester questions, the iPhone "I have accepted" notice and the testing feedback go to support@jukeanator.com; the pages no longer say "reply to my email".

**The text message.** Send one group text to all new testers, whatever phones they have, for example:

> Hey guys, sign up for JukeANator mobile app at https://www.jukeanator.com/mobile_app_testing.html and follow the instructions there, thanks!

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
- Before uploading to Google Play, follow "Day-to-day Workflow" above: its step 2 (`npm.cmd run new-version`) raises the version numbers, then build the signed bundle.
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
- **Store version on My Account.** The `@capacitor/app` plugin (8.1.2, added 2026-12-08) gives `app.js` the installed app's store version and build (`App.getInfo`), which the Help row on My Account shows after the UI version. Like voice search, it is called through `Capacitor.nativePromise`, and the row shows only the UI version when the plugin is not in the build (the website, or older app builds). It needs no permission and no `Info.plist` text. Side effect on Android: Android's own Back button (the "<" at the bottom of the screen, or the back gesture) is handled by this plugin. Without it, Back closes the app from any screen; this was seen on 2026-12-08 in the internal testing release, where Back on View Queue went to the phone's home screen. With the plugin and no back-button listener of its own, Back should go back through the app's screen history (which `app.js` records with `history.pushState`), as the on-screen back arrow does, and close the app only from the first screen. That is expected from Capacitor's documentation and not yet tested; see "Still to do".
- **Biometric Login.** The `@capgo/capacitor-native-biometric` plugin (8.9.3, added 2026-12-16) lets a patron sign back in with a fingerprint or Face ID after Sign Out. The app otherwise stays signed in through its refresh token, so biometrics matter only after Sign Out. The login screen has an **Enable Biometric Login** switch in the place where the website shows **Keep me signed in**; Settings has a **Biometric Login** switch too, which asks for the password first. When it is on, the account's email address and password are stored in the Android Keystore or iOS Keychain, one entry per server (a Private Server URL gets its own), and the login screen offers **Sign in with Fingerprint** (or Face ID). Sign Out keeps them; Delete Account removes them. A password changed elsewhere (for example through Recover Password) makes the biometric sign-in fail once: `app.js` then deletes the stored password and asks the patron to sign in with the new one. Like voice search, it is called through `Capacitor.nativePromise`, and nothing is shown on the website, in app builds without the plugin, or on phones with no fingerprint or face enrolled. Keep the plugin on 8.x: its 9.x versions require Capacitor 9. Android needs the `USE_BIOMETRIC` permission, which the plugin does not add itself, so it is declared in the app's `AndroidManifest.xml`. iOS needs the `NSFaceIDUsageDescription` text in `Info.plist` (see iOS project settings).
- **No Android backup of app data.** `android:allowBackup` is `false` in `AndroidManifest.xml` (changed 2026-12-08). With backup on, uninstalling and reinstalling the internal testing release restored the old saved sign-in (Capacitor Preferences and the WebView's localStorage). Its refresh token had already been used, since each one works only once, so the app opened on the sign-in screen instead of Home. The app keeps nothing else on the phone worth restoring. A reinstall now always starts signed out.
- **Startup with a dead sign-in.** On every platform, including the website, if the saved sign-in turns out to be invalid when the app starts (the JWT expired and the refresh token is refused or was never kept, or the server rejects the JWT), `app.js` drops it quietly and opens the signed-out Home screen. A sign-in that expires while the app is in use still opens the sign-in screen, as before. If the phone is offline at startup, the refresh token is kept and tried again later.

## iOS project settings

These were set by hand in `mobile/ios/App/App/Info.plist`, which `cap sync` does not overwrite:

- `NSLocationWhenInUseUsageDescription`: "JukeANator uses your location to confirm you are at the venue when you queue a song on its jukebox."
- `NSMicrophoneUsageDescription`: "JukeANator uses the microphone for voice search, so you can say the song or artist you are looking for."
- `NSSpeechRecognitionUsageDescription`: "JukeANator uses speech recognition to turn your voice search into text. Your voice is not sent to JukeANator."
- `NSFaceIDUsageDescription` (added 2026-12-16, for Biometric Login): "JukeANator uses Face ID to sign you back in to your account without typing your password." Without it, iOS would close the app the first time Face ID is used.
- `ITSAppUsesNonExemptEncryption` is `false`: the app uses only standard HTTPS, so App Store Connect does not ask the export-compliance question on every upload.

Add a usage text for every new permission a feature needs, in the same plain style, before the build that uses it: `NSCameraUsageDescription` for QR code scanning, and a mention of nearby venues in the location text once the location picker is sorted by distance. Do not add a text for a feature that is not in the build; App Review can question it.

The version shown to users (`MARKETING_VERSION`, matching Android's `versionName`) is in `mobile/ios/App/App.xcodeproj/project.pbxproj`, in two places (Debug and Release). `npm.cmd run new-version` (Day-to-day Workflow, step 2) sets both, so they are not edited by hand. The build number is set automatically by Codemagic.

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

- Before the next Android upload, test Android's own Back button (the "<" at the bottom of the screen, or the back swipe gesture; not the app's on-screen back arrow) with the `@capacitor/app` plugin (added 2026-12-08, see Native features): from a sub-screen such as View Queue or My Account it should return to the previous screen, and from the home screen it should close the app. Also check that My Account's Help row shows the store version and build.
- With the next Android build (backup off, see Native features): sign in, uninstall the app, reinstall it from the invite link, and check that it opens on the signed-out Home screen. Note that the build already installed was made with backup on, so this test needs the new build installed first, then the uninstall and reinstall.
- Before the next Android upload (`versionCode` 3), retest voice search on Android with plugin 8.0.0: `npm.cmd run sync`, then Sync Project with Gradle Files in Android Studio, then run it on the phone. Deferred while the iPhone app is the priority; the internal testing release already out uses 7.0.1 and is not affected.
- Test Biometric Login (added 2026-12-16, see Native features) on the Android phone before the next Android upload, and on an iPhone with the next TestFlight build: sign in with **Enable Biometric Login** on, sign out, and sign in with the fingerprint or Face ID button; then change the password on the website (Recover Password or Change Password) and check that the biometric sign-in asks for the new password and turns itself off. Also check the Settings switch, which asks for the password before turning on.
- iPhone testing of TestFlight build 1 (the setup and first install are done, 2026-12-07): voice search, the microphone, speech and location permission prompts, the geo-fence, Add Funds payment methods in the WebView, and safe areas around the notch.
- Native plugins: a barcode scanner for jukebox QR codes, and push notifications. The geo-fence already works in the Android app through the WebView's location access (`AndroidManifest.xml` declares the location permissions); on iOS it uses the `Info.plist` location text and has not been tested on an iPhone yet.
- Store submission: see [apple-appstore-submission-checklist.md](apple-appstore-submission-checklist.md) and [google-appstore-submission-checklist.md](google-appstore-submission-checklist.md).
- Verify each Add Funds payment method inside the app's WebView: card entry (Hosted Fields) first; PayPal, Venmo and Google Pay may need native plugins.
- Store accounts: both done. Apple Developer Program membership active 2026-12-07 (organization); Google Play Console organization account created 2026-11-26. All Apple account steps are done (2026-12-07): Team ID, EU trader status, App ID, the app record (Apple ID 6844036861) and the App Store Connect API key (Key ID Y9RVVQX37S). The Codemagic integration, distribution certificate and App Store profile are also done (2026-12-07). The first signed "iOS TestFlight" build (commit 5149fc1) finished on Codemagic in 2 min 40 s and uploaded to App Store Connect. Build 1 processed in TestFlight the same day; the internal group "JukeANator testers" (automatic distribution) has Thomas Myers as tester, and the forwarded invitation was redeemed on a housemate's iPhone, where the app opened and appeared to work. Next: thorough testing on an iPhone (voice search, location prompt, Add Funds payment methods, safe areas). For testers who are not App Store Connect users, use an External Testing group (Beta App Review, then email invites or a public link). Apple has no minimum tester count before submission.
- Once the store listings exist, set `mobile-app.ios-store-url` and `mobile-app.android-store-url` in the production `application.yml` so the `/get-app` QR code sends phones to the JukeANator listings, and change the App Store and Google Play badge links under the QR code in `index.html` (TODO comment there). Until then, `/get-app` sends iPhones to `https://apps.apple.com/` and Android phones to `https://play.google.com/store/apps`, and everyone else (crawlers included) to the home page, never to `/app/`. The private tester invite links are deliberately not on the website. The `web-app-url` setting was removed on 2026-12-11; an old `web-app-url` line left in an external `application.yml` is ignored.
