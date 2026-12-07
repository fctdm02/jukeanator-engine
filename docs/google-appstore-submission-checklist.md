# Google Play Submission Checklist

The complete path from the current code base to the JukeANator Android app being live on Google Play, followed by the write-ups that justify it to Google's review. The iPhone equivalent is [apple-appstore-submission-checklist.md](apple-appstore-submission-checklist.md). Background on the Capacitor wrapper is in [MobileApp.md](MobileApp.md), and on payments in [WebPaymentsWithBraintree.md](WebPaymentsWithBraintree.md) and [per-location-accounts.md](per-location-accounts.md).

A reusable, platform-only summary of the whole procedure (tools, Capacitor, Play Console account, signing, internal testing, release) is [android-google-play-master-checklist.md](android-google-play-master-checklist.md).

Items marked (done) are already in the code base. Google's policies are cited as of November 2026; confirm the current wording in the Play Console Policy Center before submitting.

**Where it stands (2026-11-26, unchanged since):** the organization developer account is fully set up and verified (Part 2, "Accounts"). Release 1 (1.0, `versionCode` 1) is in **internal testing**, the beta phase: it is available without Google review to the "JukeANator testers" email list, where testers see the temporary name "com.jukeanator.app (unreviewed)" (Part 2, "Test on real Android phones"). It is installed from Google Play on the owner's Samsung Galaxy S24+. Android work is paused while the iPhone app is set up. Before the next upload (`versionCode` 3), retest voice search with speech-recognition 8.0.0 (Part 2, "App features"). Then the store listing, App content forms and the production release follow (Part 2, from "Play Console: App content" on, and Part 10).

---

## Part 1: The case for approval

Google Play has no free-form review notes like Apple's. These write-ups go in the App access instructions (Policy, App content), in any reply to a policy rejection or appeal, and, with small changes, in the store description.

### 1a. Why song credits are paid through Braintree and not Google Play Billing

Google's Payments policy requires Google Play Billing for digital goods and services, such as in-game currency, subscriptions and digital content. It explicitly does not apply to payments for physical goods or for physical services. JukeANator's credits are a physical service:

- **The service is physical and happens at a venue.** A credit pays for a song to be played by a physical jukebox installed at a bar, restaurant or pool hall, through that venue's own sound system. The patron hears it in the room, not on the phone.
- **Credits are tied to one location.** Credits are bought for the location the patron has selected, and that location has one jukebox. The purchase screen says "Credits for *Location*. They can be used only at this location.", and the receipt email says the same. Credits cannot be used at any other location, transferred to another user, or exchanged for anything else.
- **Nothing digital is unlocked.** Credits do not stream, download or play music on the phone, and do not unlock any feature of the app. Browsing, search, playlists and favorites are free. Credits are spent only to add a song to that jukebox's queue (or to move it up).
- **It is the same service as the coin and card slot.** The same jukebox takes cash in its bill acceptor and cards in its own card reader (Nayax). Each purchase in the app is recorded in that location's financial ledger in the same way as a swipe on the card reader, and the bar owner is paid from it in the same way.
- **The jukebox can require the patron to be there.** A venue can turn on a geo-fence, so a song can be queued only from a phone that is at the venue (Part 1b).

**Suggested write-up (for App access and any policy reply):**

> JukeANator is the companion app for JukeANator jukeboxes: physical jukeboxes installed at bars, restaurants and pool halls. A patron selects the venue they are at, browses that jukebox's music library, buys song credits for that venue, and picks songs. The jukebox then plays them through the venue's sound system.
>
> Song credits are a payment for a physical service delivered at the venue, so they are outside the scope of Google Play Billing under the Payments policy. They are bought for one venue, can be used only on that venue's jukebox, and are spent only to queue songs on it. They do not stream, download or play any music on the device, and do not unlock any content or feature in the app. Payments are processed by Braintree (PayPal) and validated by our server before any credits are granted. Each purchase is recorded in the venue's accounting alongside the jukebox's cash and card revenue.
>
> A video of the whole flow at a real venue (selecting the venue, buying credits, picking a song, the song appearing in the jukebox's queue, and the jukebox playing it): (link).
>
> To review the app: sign in with (email) / (password) and select the location "(demo location name)". That location is not geo-fenced and the account already has credits there, so it can be used away from the venue.

**Wording to avoid,** because it weakens the physical-service argument:
- "wallet", "balance top-up", "coins" or "currency" for credits. "Song credits" or "song plays" are the right terms.
- "Music streaming" or "music player" in the listing.
- A purchase screen that does not name the venue.

### 1b. Why the app is more than a website in a wrapper

Google's Spam and Minimum Functionality policy rejects apps whose main purpose is to show a website in a WebView, and apps that add nothing to it. The app is built with Capacitor, so its screens come from the same code as the Web/Mobile UI. The case rests on what the app does on the phone that the website cannot, or cannot do as well. Each item below says whether it is in place today. **The items marked "to build" are what will carry this argument, so build at least the first three before the first submission.**

- **GPS location for the geo-fence (in place).** A venue can require patrons to be at the venue to queue songs. The app reads the phone's GPS position when a song is queued, and sends it with the request, and the server checks it against the venue's location (`GeoFenceController`). This keeps remote users from taking over a bar's jukebox. `AndroidManifest.xml` declares the foreground location permissions, and Capacitor shows Android's own permission prompt the first time a geo-fenced location asks for the position. The native Capacitor Geolocation plugin is an optional later improvement.
- **Scanning the QR code on the jukebox (to build).** Each jukebox shows a QR code. Scanned with the app's camera scanner (for example `@capacitor-mlkit/barcode-scanning`, which uses Google's ML Kit), it should select that venue directly. Today the printed QR code points at the generic `/get-app` address; a per-location code (for example `/get-app?location=<id>`) plus scanner support in the app is needed.
- **Nearby venues (to build).** Sort the location picker by distance from the phone's GPS position, so the venue the patron is in appears first.
- **Voice search (built).** A microphone button inside the search bar turns speech into a search, using Android's own speech recognizer through a native plugin. The app's WebView does not offer Chrome's speech interface to web pages, so this is a native feature. See "Voice search" below.
- **Mobile keyboard for search (in place).** The search screen uses a search-type field, so the phone shows its search keyboard with a Search key (`enterkeyhint="search"`), and the keyboard's voice typing key (Gboard's microphone) works in it. The search box on the home screen is a plain text field and should get the same attributes.
- **Push notifications (to build).** For example "Your song is up next at *Venue*" and "Your song is playing now". The server already knows the moment each song starts (the live queue events), so this needs the Capacitor Push Notifications plugin, Firebase Cloud Messaging, and a sender on the server.
- **Live queue and now playing (in place).** The app keeps a live connection to the server and shows the jukebox's queue, the song playing and the patron's credit balance changing in real time.
- **Haptics (to build, small).** A short vibration when a song is queued or a purchase succeeds (Capacitor Haptics).
- **Opening email links in the app (to build).** Android App Links, so the account verification link opens the app instead of the browser. This needs `/.well-known/assetlinks.json` on the server, which `SecurityConfig` does not yet allow without signing in.
- **Native payment sheets (to verify).** Card entry works in the WebView. PayPal, Venmo and Google Pay switch to other apps or pop-up windows, so they may need native handling in the app, and Venmo cannot run inside a WebView at all; hide any method that does not work in the app before submitting.
- **Playing media on the phone (future, not implemented).** A later version is planned to play the patron's own media files on the phone. This would be a further native capability (a media playback service, the notification and lock-screen player). Keep it completely separate from credits: credits must never pay for anything played on the phone, or the physical-service argument above no longer holds.

**Suggested write-up (add to the one in 1a when replying to a policy question):**

> The app uses the device's location to confirm that a patron is at the venue before queueing a song on a venue's jukebox (venues can turn this on to stop remote users controlling their jukebox), scans the QR code on the jukebox to connect to it, sorts venues by distance, supports voice search through the device's speech recognition, and sends a notification when the patron's song is about to play. The music library, queue and now-playing information update live from the jukebox.

Edit it so that it lists only what the submitted build actually does.

### Voice search

- **How it works.** A thin-line microphone sits at the right end of both search bars, on the home screen and on the search screen (`app.js`, "Voice search"; styles `.voice-search-btn` in `style.css`). Tapping it starts listening: the microphone turns orange inside a softly pulsing ring, the field reads "Listening…", and the words fill in as they are recognized. When the patron stops talking (about 1.5 seconds of silence), the search runs. Tapping the microphone again stops listening without searching and keeps the words heard so far. The home screen's microphone opens the search screen already listening.
- **Native in the app.** Inside the app it uses the phone's own speech recognizer through `@capacitor-community/speech-recognition` (in `mobile/package.json`). The UI is plain script with no bundler, so `app.js` calls the plugin through Capacitor's native bridge (`Capacitor.nativePromise` and `Capacitor.addListener`). The button appears only when the plugin is installed in the build.
- **Plugin version.** Upgraded from 7.0.1 to 8.0.0 (for Capacitor 8) on 2026-12-04. The reason was iOS: 7.x does not support Swift Package Manager, so it was left out of the iPhone build. The methods and events `app.js` uses (`available`, `checkPermissions`, `requestPermissions`, `start`, `stop`, `partialResults`, `listeningState`) are the same in 8.0.0, so the web code did not change. The upgrade also changes the Android build, so voice search must be retested on Android before the next Android upload (Part 2, "App features"). The internal testing release already out (1.0, `versionCode` 1) uses 7.0.1 and is not affected.
- **In browsers.** Chrome, Edge and Safari use their built-in speech recognition (the Web Speech API). Browsers without it, such as Firefox, show no button. The phone keyboard's own dictation key works in the search field everywhere.
- **Android permissions.** The plugin's own manifest adds `RECORD_AUDIO` and the `<queries>` entry for `android.speech.RecognitionService` (needed on Android 11 and later to find the phone's recognizer) to the app when it is built, so `AndroidManifest.xml` needs no change. Android asks the patron for the microphone on the first tap.
- **Where the audio goes.** Google's recognizer may send the audio to Google to recognize it, depending on the phone. Say so in the privacy policy and the Data safety form.

---

## Part 2: Checklist

### Accounts

The developer account was created on 2026-11-26. A personal developer account from about ten years ago (an early JukeANator prototype) was closed by Google for inactivity on 2024-03-20; it cannot be reopened and was declared as another account during sign-up.

- [ ] (done 2026-11-26) Account type: **organization**, for Digital Jukebox Technologies, L.L.C. (D-U-N-S registered). An organization account does not need the closed test with 12 testers for 14 days that new personal accounts need.
- [ ] (done 2026-11-26) Owner Google account: **tom.myers@jukeanator.com**, created at https://accounts.google.com/signup with "Use your existing email" (no Gmail mailbox). The address is a Postfix forward on the production server (`/etc/postfix/virtual`) to the owner's Yahoo inbox, so all Google mail for it arrives there. The owner cannot be changed later. Use it in its own browser (Edge) so it does not mix with a personal Google account.
- [ ] Turn on 2-Step Verification for tom.myers@jukeanator.com (https://myaccount.google.com/security) and keep the backup codes with the password.
- [ ] (done 2026-11-26) Signed up at https://play.google.com/console/signup and paid the 25 USD fee. Answers given, kept consistent with Part 1a:
  - Developer name (shown on Google Play): JukeANator.
  - Payments profile: created from the Dun and Bradstreet record, so the legal name ("Digital Jukebox Technologies, L.L.C.") and the Royal Oak address match it.
  - Public profile and contact email: support@jukeanator.com (also forwarded to Yahoo). The developer phone number, name, address and D-U-N-S number are public.
  - Apps: 1 app; earns money through "Other" (payments for song plays on physical jukeboxes at venues, through Braintree), deliberately not "In-app purchases"; app categories: None of the above (not a financial app).
- [ ] (done 2026-11-26) Trader status declared as **Trader** (EU Digital Services Act). The public profile details are shown to users in the EEA and UK under "About the provider".
- [ ] (done 2026-11-26) Organization website verified. jukeanator.com is a Domain property in Google Search Console (https://search.google.com/search-console, owner tom.myers@jukeanator.com), verified through Cloudflare, which added a `google-site-verification=...` TXT record at the root of the zone. **Never delete that TXT record**: removing it removes the verification.
- [ ] (done 2026-11-26) Identity verification: the organization with the IRS EIN letter, and the owner's personal details and ID. Google approved it the same day ("Your identity has been verified" email to tom.myers@).
- [ ] (done 2026-11-26) Phone numbers verified (Account details, Contact details tab): the contact phone number (private) and the developer phone number (public). Both email addresses (support@) also show as verified.
- [ ] (done 2026-11-26) App created in Play Console: name JukeANator, package `com.jukeanator.app` (permanent), default language English (United States), App, Free. Declarations accepted: Developer Program Policies, Play App Signing Terms of Service, US export laws. Nothing is uploaded or published yet.
- [ ] (checked 2026-11-26) Package name: the old prototype was `com.djt.jukeanator.mobile` (shown as "Suspended by Google" in the old account). Package names stay taken forever, but the new app uses `com.jukeanator.app` (`mobile/capacitor.config.json`, `mobile/android/app/build.gradle`), so there is no conflict. Do not reuse the old id.
- [ ] Optional: ask Google Play developer support about the payment model before the first submission, and keep the answer in writing. In Play Console, open the Help (question mark) menu and choose Contact support, or start from https://support.google.com/googleplay/android-developer.

The Apple Developer Program enrollment for the iPhone app reuses the same company details: the organization Digital Jukebox Technologies, L.L.C., its D-U-N-S number and Dun and Bradstreet legal name and address, the website, and `tom.myers@jukeanator.com` as the owner (Apple Account) email. Keep the two stores' answers consistent. The enrollment steps are in the Apple checklist, Part 12; Apple enrollment does not change anything in Play Console.

Other consoles used later in this checklist:

- Google Pay and Wallet Console, for the Google Pay merchant id: https://pay.google.com/business/console
- Firebase console, for push notifications and `google-services.json`: https://console.firebase.google.com
- Play Console Help Center, for policies and requirements: https://support.google.com/googleplay/android-developer

### Server (production)

- [ ] (done) CORS allows the app origin `https://localhost` (`SecurityConfig`, `app.cors.allowed-origins`).
- [ ] (done in code) Credits are tied to one location (V2 migration). Deploy it to production, after refunding or voiding any real test purchases in Braintree.
- [ ] Production Braintree credentials are set on the production server, and `braintree.environment` is `production`. For Google Pay, register in the Google Pay and Wallet Console, then switch `initGooglePay()` to `PRODUCTION` with the merchant id.
- [ ] A demo location for the reviewer: a real jukebox (or a slave that stays connected) with music, no geo-fence, and credits on the demo account at that location.
- [ ] An account deletion web page. Google requires a link, outside the app, where a user can ask for their account and data to be deleted. Either a page on the website that explains how to delete the account from the web UI's Account screen, or one that takes a request by email.
- [ ] The privacy policy (`https://www.jukeanator.com/privacy_policy.html`) mentions location, camera, microphone and speech use (once those are used) and the payment processor.

### App features (Part 1b)

- [ ] (done) Location permissions in `mobile/android/app/src/main/AndroidManifest.xml`: `ACCESS_FINE_LOCATION` and `ACCESS_COARSE_LOCATION`, foreground only (background location would need a separate declaration). GPS is declared optional, so Play still offers the app to devices without it. A refused permission tells the patron to allow location for JukeANator in the phone's Settings app. Optional later: `@capacitor/geolocation` in `getGeoPosition()`.
- [ ] QR code scanning of the jukebox (`CAMERA` permission), and per-location QR codes.
- [ ] Location picker sorted by distance.
- [ ] (done; tested on a Samsung Galaxy S24+ on 2026-11-25 with plugin 7.0.1) Voice search. After pulling, run `npm install` and `npm run android` in `mobile`, then Sync Project with Gradle Files in Android Studio, so the plugin is in the build.
- [ ] Retest voice search on Android with `@capacitor-community/speech-recognition` 8.0.0 (upgraded 2026-12-04 for the iPhone app): `npm.cmd install` and `npm.cmd run android` in `mobile`, Sync Project with Gradle Files, run the app on the phone, then repeat the microphone checks in "Test on real Android phones" below. **Deferred until the next Android upload** (`versionCode` 3) while the iPhone app is the priority. Internal testing release 1 (1.0, `versionCode` 1, 2026-11-26) was built with 7.0.1, its voice search works, and it stays as it is, so testers are not affected. The next bundle built from this code base is the first Android build with 8.0.0, so do this retest before uploading it.
- [ ] Push notifications (Firebase project, `google-services.json`, `POST_NOTIFICATIONS` permission for Android 13 and later).
- [ ] Haptics on queue and purchase.
- [ ] The home-screen search box uses `type="search"` and `enterkeyhint="search"`.
- [ ] Consider renaming the "Add Funds" tab to "Buy Song Credits": "funds" suggests a wallet.

### Build

- [ ] (done) Capacitor project in `mobile/android`; application id `com.jukeanator.app` (permanent once uploaded); app icon and splash screen.
- [ ] (done) `targetSdkVersion` 36 (`mobile/android/variables.gradle`), which meets Google's target API level requirement for new apps. Check the requirement again before each yearly deadline.
- [ ] `versionCode` and `versionName` in `mobile/android/app/build.gradle`. The first upload (2026-11-26) used `versionCode 1`, `versionName "1.0"`; the next upload is `versionCode 3`, `versionName "1.0.1"` (the same version as the iPhone app's `MARKETING_VERSION`). **Increase `versionCode` before every new upload** (Play rejects a bundle whose version code was already used), and raise `versionName` as wanted.
- [ ] (done 2026-11-26) Upload keystore created: `C:\Users\jukeanator\keystores\jukeanator-upload.jks`, key alias `upload`, valid 25 years. Outside git. Keep a second copy (USB drive or private cloud folder) and both passwords in the password manager and on paper; losing it blocks updates until Google support resets the upload key. When creating a keystore in Android Studio, do not put a comma in any certificate field (for example the Organization): Android Studio does not escape it and fails with "Failed to create keystore".
- [ ] How to build a signed bundle (each release): in `mobile`, first `npm.cmd install` if `mobile/package.json` changed since the last build (a plugin added or upgraded); then `npm.cmd run sync` (or `npm.cmd run android` if Android Studio is not open); in Android Studio, File, Sync Project with Gradle Files; then Build, Generate Signed App Bundle or APK, Android App Bundle, choose the existing keystore and alias `upload`, Next, click **release** in Build Variants so it is highlighted, Create. Output: `mobile/android/app/release/app-release.aab` (ignored by git).
- [ ] (done 2026-11-26) Play App Signing: the first release used the Google-generated app signing key; the keystore above is only the upload key.
- [ ] **The Android app stays a local build.** The cloud build service Codemagic (`codemagic.yaml` at the repository root) builds only the iPhone app, because Apple's tools need a Mac; its setup is in the Apple checklist, Part 11, section 5 (after the Apple enrollment in Part 12). Nothing in it changes the Android build or the upload keystore. Codemagic could also build and upload the Android bundle later, but that would mean uploading the keystore and a Play service account key to Codemagic, and is not planned.
- [ ] **Commit `mobile/ios` with Android changes.** `npm.cmd run sync` and `npm.cmd run android` also update the iOS project in `mobile/ios`. When a web UI or plugin change is committed for an Android release, commit the `mobile/ios` changes from the same sync too, so the next Codemagic build of the iPhone app contains the same web UI.

### Test on real Android phones

- [ ] Sign up, email verification, sign in, sign out, password change, Delete Account (done in the app).
- [ ] Select a location; browse, search (keyboard Search key, keyboard voice typing, and the microphone button: allow and refuse the permission, a short and a long phrase, tapping the microphone again to stop); queue a song; see it in the live queue.
- [ ] Geo-fence at a fenced location: the Android location prompt appears; queueing works at the venue and is refused away from it; a refused permission gives a clear message.
- [ ] Add Funds with each payment method that will be offered (card first). Hide the rest. Check that the receipt email arrives and names the location.
- [ ] Credits bought at one location do not show or work at another.
- [ ] A small and a large phone, Android 7 (`minSdkVersion` 24) if a device is available, the system back button, poor network (an offline location gives a clear message).
- [ ] (done 2026-11-26) Internal testing track: release 1 (1.0, `versionCode` 1, voice search on plugin 7.0.1) available to internal testers (no Google review). Tester email list "JukeANator testers" (up to 100 Google accounts; add friends later under Internal testing, Testers, edit the list; the opt-in link stays the same). Until the store listing is set up and reviewed, testers see the temporary app name "com.jukeanator.app (unreviewed)".
- [ ] (done, confirmed 2026-12-05) Install release 1 from Google Play on the S24+: first uninstall the copy installed from Android Studio (debug-signed, so Play cannot update it), then open the opt-in link (Internal testing, Testers, Copy link) on the phone with the tester Google account, Accept invitation, install.
- [ ] Closed testing track: optional for this organization account (the 12 testers for 14 days rule applies only to new personal accounts). Useful later as a closer preview of review, with an email list or a Google Group.

### Play Console: App content (Policy section)

- [ ] Privacy policy URL.
- [ ] App access: "All or some functionality is restricted", with the demo account, the demo location, and the write-up from Part 1a.
- [ ] Ads: the app contains no ads.
- [ ] Content rating (IARC questionnaire). Venues include bars, so answer the alcohol references question honestly; music lyrics may contain mature language.
- [ ] Target audience: 18 and over, so the app is not subject to the Families policy.
- [ ] Data safety form. Collected and linked to the user: name, email address, purchase history, approximate and precise location (when the geo-fence is used), and voice audio if voice search sends audio off the phone (on-device recognition does not). Payment card details are collected by Braintree, not by the app. Data is encrypted in transit. Users can request deletion (the app's Delete Account, plus the web page above).
- [ ] Account deletion: the in-app path and the web page URL.
- [ ] Financial features declaration: the app is not a financial services app (it does not offer banking, loans, money transfer or crypto). Answer accordingly.
- [ ] Government, news and health declarations: not applicable.

### Store listing

- [ ] App name, short description (80 characters) and full description. Describe a jukebox remote for venues; do not use "streaming".
- [ ] Category: Music and Audio.
- [ ] App icon (512 x 512), feature graphic (1024 x 500), phone screenshots (at least 2; show the venue picker, the location notice on the purchase screen, the queue and now playing).
- [ ] Contact email and website; support URL.
- [ ] The video from Part 1a, uploaded to YouTube (unlisted is fine) for the replies to reviewers. Optionally a promo video for the listing.

### Release and after approval

- [ ] Promote the tested release to Production. A staged rollout (for example 20 percent first) limits the impact of a bad release.
- [ ] If rejected under the Payments policy, appeal citing the physical-services exception and the points in 1a; if rejected under Minimum Functionality, list the native features the build uses.
- [ ] After approval, set `mobile-app.android-store-url` in the production `application.yml` and restart, so the `/get-app` QR codes send Android phones to Google Play.
- [ ] Every web UI change reaches app users only through a new app build and review.

---

## Part 3: Dev env setup (Windows PC)

A one-time setup for a Windows PC that has never built this project's Android app before. The PC that actually built the app in beta already has all of this in place (the keystore path in Part 2's "Build" section, `C:\Users\jukeanator\keystores\...`, is on that machine) — this section is for a replacement PC, a second developer, or rebuilding after a reinstall. The iPhone equivalent, for an Apple Silicon or Intel Mac, is [apple-appstore-submission-checklist.md](apple-appstore-submission-checklist.md).

### 1. Install git

Download **Git for Windows** from [git-scm.com](https://git-scm.com/download/win) and run the installer with the default options (they include Git Bash, which the commands below assume). Verify from Git Bash:

```
git --version
```

### 2. Create SSH keys for GitHub

The repo's remote is SSH (`git@github.com:fctdm02/jukeanator-engine.git`), so this PC needs its own key added to the `fctdm02` GitHub account. From Git Bash:

```
ssh-keygen -t ed25519 -C "tmyers1@yahoo.com"
```

Accept the default location and set a passphrase. To have Windows remember it across reboots, run this once in an **elevated** PowerShell (not Git Bash):

```
Get-Service ssh-agent | Set-Service -StartupType Automatic
Start-Service ssh-agent
```

Then, back in Git Bash:

```
ssh-add ~/.ssh/id_ed25519
clip < ~/.ssh/id_ed25519.pub
```

Paste the copied key at GitHub, Settings > SSH and GPG keys > New SSH key. Confirm and clone:

```
ssh -T git@github.com
git clone git@github.com:fctdm02/jukeanator-engine.git
```

### 3. Configure git (identity and a few defaults)

Match the identity the existing commits use (`git log` shows `Tom Myers <tmyers1@yahoo.com>`):

```
git config --global user.name "Tom Myers"
git config --global user.email "tmyers1@yahoo.com"
```

A few defaults worth setting on a new machine:

```
git config --global init.defaultBranch main
git config --global pull.rebase false
git config --global core.autocrlf true
```

`core.autocrlf true` is the Windows-specific one here (with no equivalent in the Mac setup): it converts line endings to CRLF on checkout and back to LF on commit, which keeps a repo that's also touched from Mac/Linux machines from showing every line as changed.

### 4. Install Android Studio

Android's equivalent of Xcode: download **Android Studio** from [developer.android.com/studio](https://developer.android.com/studio) and run the installer with the default options. Unlike the iOS side, this one install gives everything needed — it bundles its own JDK and installs the Android SDK, platform tools (`adb`) and an emulator through its own setup wizard on first launch. (This is a different, unrelated JDK from the Java 25 in [WindowsConfig.md](../WindowsConfig.md) — that one runs the jukebox *server* `.war` file on a kiosk PC; Android Studio's bundled JDK only builds the app and is never used to run the server.)

After setup, open **SDK Manager** (Tools menu, or the welcome screen) and confirm the SDK Platform matching `targetSdkVersion` 36 (`mobile/android/variables.gradle`) is installed, along with SDK Platform-Tools.

### 5. Install Node.js and npm

Capacitor's CLI and this project's `mobile` scripts need Node (current LTS, version 22 or newer, per [MobileApp.md](MobileApp.md)). Download the Windows installer (the `.msi`) from [nodejs.org](https://nodejs.org) and run it with the default options:

```
node -v
npm -v
```

### 6. Install Capacitor and the Android native project

Capacitor is an npm dependency already declared in `mobile/package.json` (`@capacitor/core`, `@capacitor/android`, `@capacitor/cli`), not a separate install:

```
cd mobile
npm install
npx cap add android
```

That generates `mobile/android`, already committed to the repo on the existing build machine — on a fresh clone it's already there, so this step is usually just `npm install` followed by opening it (`npm run android`, per [MobileApp.md](MobileApp.md)'s "Day-to-day workflow"), not `cap add` again.

### 7. Install fastlane, and automate Play Console uploads

[fastlane](https://fastlane.tools) does the same job here as on iOS (see the matching section in the Apple checklist): it automates building and uploading a release, replacing the manual Android Studio "Generate Signed App Bundle" steps in Part 2's "Build" section with one command once it's set up. It needs Ruby, which Git for Windows includes, so no separate install for that:

```
gem install fastlane -NV
```

Set it up from `mobile/android`:

```
cd mobile/android
fastlane init
```

For Android, `fastlane init` asks for the package name (`com.jukeanator.app`) and a **Google Play service account JSON key** rather than an Apple ID — create one in the Google Cloud project linked to the Play Console (APIs & Services > Credentials > Create Service Account), grant it access under Play Console, Users and Access, and download its JSON key. Keep that file out of git, the same way the Apple checklist keeps the App Store Connect `.p8` key out of git.

A `supply` lane in `mobile/android/fastlane/Fastfile` uploads a signed bundle straight to a track:

```ruby
default_platform(:android)

platform :android do
  lane :internal do
    upload_to_play_store(track: "internal", aab: "app/release/app-release.aab")
  end
end
```

`fastlane internal` then pushes a build to the Internal testing track in one command, instead of the manual upload in Part 2's "Build" section.

### 8. Everything else

- **A code editor.** Not required, but [Visual Studio Code](https://code.visualstudio.com) is a common choice for editing the shared web UI (`src/main/resources/static/app`) alongside Android Studio for the native project and signing.
- **The upload keystore** (Part 2, "Build") is specific to the one PC that created it and is intentionally outside git — a replacement or second PC needs a copy of `jukeanator-upload.jks` and its password from the backup copy and password manager noted there, not a newly generated keystore (a different upload key would need Google support to reset).
- **An Android phone for testing**, with the Google account that's on the "JukeANator testers" internal testing list (Part 2, "Test on real Android phones"), and USB debugging turned on (Settings > About phone, tap Build number 7 times, then Settings > Developer options > USB debugging) to run builds from Android Studio directly.
- **Java and Maven** (building the Spring Boot server itself, `pom.xml` at the repo root) are not needed just to build the Android app against the production server — only install them if this PC will also run the backend locally; see the repo's [README.md](../README.md).

---

## Part 4: Android App Links and push notifications setup

The two "to build" capabilities flagged in Part 1b: opening the email verification link in the app instead of the browser, and "Your song is up next" / "Your song is playing now" notifications.

### 1. Android App Links

Goal: tapping the verification link opens the app directly, the same outcome as Universal Links on iOS, but verified differently — Android checks a **Digital Asset Links** file against the APK's own signing certificate, rather than a Team ID.

- [ ] Get the app's signing certificate SHA-256 fingerprints. Because Play App Signing is enabled (Part 2, "Build"), the certificate installed on patrons' phones is Google's own re-signing key, not the upload key — so the assetlinks.json file needs **both** fingerprints: the one Play Console shows under Setup > App integrity > App signing ("App signing key certificate"), and the upload key's own, from:
  ```
  keytool -list -v -keystore C:\Users\jukeanator\keystores\jukeanator-upload.jks -alias upload
  ```
- [ ] Host `https://www.jukeanator.com/.well-known/assetlinks.json`, reachable without signing in — this is the exact gap Part 1b already flags ("which `SecurityConfig` does not yet allow without signing in"), so that server change needs to land alongside this file:
  ```json
  [{
    "relation": ["delegate_permission/common.handle_all_urls"],
    "target": {
      "namespace": "android_app",
      "package_name": "com.jukeanator.app",
      "sha256_cert_fingerprints": [
        "PLAY_APP_SIGNING_FINGERPRINT",
        "UPLOAD_KEY_FINGERPRINT"
      ]
    }
  }]
  ```
- [ ] Add the intent filter to `mobile/android/app/src/main/AndroidManifest.xml` (Capacitor does not add this automatically, unlike enabling a capability in Xcode):
  ```xml
  <intent-filter android:autoVerify="true">
    <action android:name="android.intent.action.VIEW" />
    <category android:name="android.intent.category.DEFAULT" />
    <category android:name="android.intent.category.BROWSABLE" />
    <data android:scheme="https" android:host="www.jukeanator.com" android:pathPrefix="/app" />
  </intent-filter>
  ```
- [ ] Handle it in the app with the Capacitor App plugin (`App.addListener('appUrlOpen', ...)`), the same listener used on the iOS side, so one piece of app code covers both platforms' verification-link handling.
- [ ] Verify with `adb shell pm get-app-links com.jukeanator.app` on a test device after installing — it should report the domain as verified.

### 2. Push notifications (Firebase Cloud Messaging)

This is the canonical setup — the Apple checklist's Part 4 recommends routing iOS through the same Firebase project rather than building a separate direct-to-APNs sender, so this Firebase project ends up serving both apps from one server-side integration.

- [ ] Create a project at the [Firebase console](https://console.firebase.google.com) (owner: `tom.myers@jukeanator.com`, the same account used for the Play Console, per Part 2).
- [ ] Add an Android app to it with package name `com.jukeanator.app`, and download `google-services.json` into `mobile/android/app/`.
- [ ] Install the plugin and sync:
  ```
  cd mobile
  npm install @capacitor/push-notifications
  npx cap sync android
  ```
- [ ] Declare `POST_NOTIFICATIONS` in `AndroidManifest.xml` and request it at runtime — required from Android 13 (API 33) on; earlier versions don't need the runtime prompt. Part 2's "App features" checklist already flags this permission.
- [ ] In the app, register for a token only when running natively (`Capacitor.isNativePlatform()`), send it to the server, and store it against the user and location — the same pattern already used for the native-vs-browser split in the voice search plugin.
- [ ] Server sender: send through Firebase Cloud Messaging using a service account key from this same Firebase project. When the iOS app is built, upload the APNs `.p8` key (from the Apple checklist's Part 4) to this project's Cloud Messaging settings so the one server integration reaches both platforms. That key can be created only after the Apple Developer Program enrollment (Apple checklist, Part 12), and it is a different key from the App Store Connect API key that Codemagic uses.
- [ ] Wire the send into the point where a queued song reaches the front of a jukebox's queue or starts playing — the same live queue events behind the real-time UI.
- [ ] Test on a real Android phone; emulator push delivery through Google Play services can be unreliable depending on the system image used.
- [ ] Once both are live, update Part 1b's "to build" labels and the write-up, and check off the matching lines in Part 2's "App features" checklist.

---

## Part 5: Play Store screenshots and video setup

Part 2's "Store listing" checklist names what's needed; this is how to actually produce it.

### 1. Screenshots and graphics

- **Phone screenshots** (at least 2, up to 8): capture from the Android Studio emulator, matching whatever device profile is handy — the emulator toolbar's camera icon saves a PNG at the emulator's exact resolution, no cropping needed. For a real device instead: `adb exec-out screencap -p > screenshot.png`.
- **To show the geo-fenced location notice without being at a venue**, use the emulator's Extended Controls > Location tab to set a custom latitude/longitude matching the demo venue, the same trick as the iOS Simulator's Location menu in the Apple checklist.
- **Shots to take** (from Part 2): the venue picker, the location notice on the Add Funds screen (naming the venue), the live queue, and now playing — the same list used for the iPhone screenshots, since it's the same UI.
- **App icon** (512×512, 32-bit PNG) and **feature graphic** (1024×500, the banner shown at the top of the listing and in some Play Store promotional placements — this one has no iOS equivalent). Both come from the same source art already used for the native app icon in [MobileApp.md](MobileApp.md)'s "App icon and splash screen" section.
- **Optional:** fastlane's Android actions can also drive screenshot capture across devices/locales automatically (`fastlane supply` with a `screenshots` folder), but for a handful of hand-picked shots the emulator's own screenshot button is simpler.

### 2. The reviewer video, and an optional promo video

The same demo video from the Apple checklist's Part 5 (venue selection, buying credits, picking a song, the jukebox queueing and playing it) is reused here — **one recording session covers both submissions.**

- Google Play's App access declaration (Part 2, "Play Console: App content") takes a **link**, not a direct attachment like Apple's App Review notes — upload the recording to YouTube as **unlisted** (findable only with the link, not search or the channel page) and put that link in the App access write-up from Part 1a.
- Optionally, a separate short **promo video** can be added to the public store listing itself (visible to everyone, unlike the unlisted reviewer video) — this is purely a marketing extra, not required, and would need its own, more polished edit since it's customer-facing.

---

## Part 6: Play Store privacy policy and Data safety setup

### 1. The privacy policy page

The page at [privacy_policy.html](../src/main/resources/static/privacy_policy.html) already covers account info, location for the geo-fence, voice search and where that audio goes, and Braintree/PayPal for payments — the items Part 2's "Server (production)" checklist calls for. Keep two things in sync with it:

- [ ] When push notifications (Part 4) ship, add a line covering the device push token.
- [ ] Before submitting, read it against the Data safety answers below — a mismatch between the two is a common cause of a policy rejection, on Google Play as much as the App Store.

### 2. The Data safety form

Play Console, App content > Data safety. Part 2 already has the summary answer; filling the form itself means walking each category and matching it:

- **Personal info** — name, email address. Collected, shared: no, linked to the user: yes.
- **Financial info** — purchase history. Collected, linked to the user: yes. Card numbers themselves are Braintree's, not the app's, the same distinction as the Apple checklist's "Financial Info" note — decide deliberately whether a saved card's brand/last-four stored server-side counts here, rather than leaving it off by default.
- **Location** — approximate and precise, collected only at geo-fenced locations, only at the moment a song is queued, not stored. Purpose: app functionality, not advertising or analytics.
- **Audio** — No for the app itself: voice search audio goes to the device's own speech recognizer (Google's, on Android), not to the JukeANator server, so this isn't data the app collects, only data the OS's recognizer may process.
- Everything else (Health and fitness, Messages, Photos and videos, Web browsing, App activity shared with third parties, etc.) is Not collected.
- Confirm "Data is encrypted in transit" (true — HTTPS) and the account/data deletion answer points at both the in-app Delete Account and the web page from Part 2's "Server (production)" checklist.

### 3. Keep it current

Like the App Privacy answers on the Apple side, this isn't fill-once — a build that starts collecting something new (a push token, a QR-scanned location id) needs the form revisited before that version goes out.

---

## Part 7: Content rating and export/legal declarations setup

### 1. Content rating (IARC questionnaire)

Google Play's rating comes from one questionnaire that then generates the actual regional labels (ESRB in the US, PEGI in Europe, USK in Germany, and others) automatically — the same "answer once, several labels come out" shape as Apple's Age Ratings system in the Apple checklist's Part 7, run through the International Age Rating Coalition instead. Fill it out under Play Console, App content > Content rating.

The two questions actually relevant here, matching Part 2's note:

- **Alcohol, tobacco or drug references** — venues are bars, restaurants and pool halls, named in the app itself: answer honestly rather than defaulting to "none".
- **Mature or suggestive content, via the music library** — the catalog isn't filtered for explicit lyrics, so this should reflect that rather than assuming a clean rating; revisit it if content filtering is ever added as a feature.
- Everything else the questionnaire asks (violence, sexual content, gambling, user-generated content, shared location with other users) is No.
- Target audience and content: Part 2 already sets this to 18 and over, which keeps the Families policy (extra rules for apps that target children) out of scope entirely.

### 2. Export and legal declarations

Unlike Apple's per-upload export compliance question, this was a one-time checkbox already accepted when the app was created (Part 2, "Accounts": "Declarations accepted: Developer Program Policies, Play App Signing Terms of Service, US export laws."). There's nothing further to configure here unless the app starts shipping its own custom cryptography beyond standard HTTPS, which would be a reason to revisit it — the same condition that would reopen the question on the Apple side.

---

## Part 8: Play Console agreements, payments profile, and banking/tax setup

Part 2's "Accounts" section shows this is already mostly done (dated 2026-11-26) — this section explains what each piece actually is and why, plus what's genuinely still open.

### 1. What's already in place, and why

- **The Payments profile**, built from the Dun & Bradstreet record, was needed to pay Google's one-time 25 USD registration fee — it's a *buyer*-side profile for that charge, not a payout setup. Because the app earns through "Other" (Braintree, outside Google Play entirely) rather than Google Play Billing, there's no revenue flowing through Google for this app, so — like Apple's Paid Applications Agreement in the Apple checklist's Part 8 — no payout bank account or tax form is needed here either, for the same underlying reason on both stores: nothing is sold through the platform's own billing system.
- **Trader status: Trader**, under the EU Digital Services Act, already declared — the Android equivalent of the same declaration flagged as likely needed on the Apple side (Apple checklist, Part 8); here it's already done rather than still pending.
- **Identity verification and phone verification** are both done.

### 2. What's still open

- [ ] Turn on 2-Step Verification for `tom.myers@jukeanator.com` (Part 2 already lists this as outstanding) — do this before relying on this account for anything else, since it's the single sign-in for the whole Play Console presence.
- [ ] If a future unrelated feature ever needs real Google Play Billing (not song credits, which stays on Braintree per Part 1a), a Merchant account and bank details would need setting up under Payments profile then — not speculatively now.

### 3. Account roles

Add at least one other user under Users and permissions in Play Console, even with one person doing the work. Part 2's own account history — a personal developer account from about ten years ago, closed by Google for inactivity, never recoverable — is this checklist's own concrete example of why a single point of failure on an account that can't be transferred is a real risk.

---

## Part 9: Play Store listing and marketing setup

Part 2's "Store listing" checklist names the fields; this is how to use them well.

### 1. Name, descriptions, and graphics

- **Short description** (80 characters): the one line shown before "Read more" on the listing — make it earn its space, not just restate the app name.
- **Full description** (4000 characters): same vocabulary as Part 1a and the App access write-up — "song credits", the venue-by-venue framing, no "streaming" or "wallet".
- **App icon** (512×512) and **feature graphic** (1024×500): covered in Part 5.
- **Contact email, website, and support URL** (Part 2 already lists these): make sure the support URL actually resolves to something useful, the same requirement as the Apple listing.

### 2. Category and pricing/distribution

- Category: Music and Audio, per Part 2.
- Price: Free.
- **Countries:** worth narrowing deliberately to where jukeboxes actually are, the same reasoning as the Apple checklist's Part 9 — there's no benefit to a listing in a country with no venue yet, and it's one less thing to think about for Trader-status and data-protection differences across regions. Start narrow and widen as venues do.

### 3. Marketing extras (optional, not needed for the first submission)

- **Store listing experiments:** Play Console can A/B test different icons, graphics or descriptions against each other automatically — the Android equivalent of Apple's Product Page Optimization. Worth it once there's enough install traffic for a test to mean anything, not before the first release.
- **Custom store listings:** different listing text or graphics for different traffic sources (for example a QR code printed on a jukebox versus organic search) — an optional later refinement.
- **A promo video** on the public listing itself (Part 5) is separate from the unlisted reviewer video, and also optional.

---

## Part 10: Final submission and release checklist

Submission day, pulling Parts 1 through 9 together into one pass.

### 1. The day before

- [ ] Accounts in order: 2-Step Verification on, Trader status and Payments profile already done (Part 2, Part 8).
- [ ] A build tested end to end on a real Android phone through the Internal testing track (Part 2, "Test on real Android phones"), including anything from Part 4 (App Links, push) shipping in this version.
- [ ] Screenshots, feature graphic, and the reviewer video ready (Part 5).
- [ ] Privacy policy live and matching the Data safety answers (Part 6).
- [ ] Content rating and target audience set (Part 7).
- [ ] Listing text finalized (Part 9).
- [ ] Production server deployed with whatever this version depends on: CORS for the app origin, the credits-per-location migration, production Braintree and Google Pay credentials (Part 2, "Server (production)").

### 2. Build and upload

- [ ] Increase `versionCode` in `mobile/android/app/build.gradle` (Play rejects a bundle whose version code was already used) and raise `versionName` as wanted.
- [ ] Build a signed bundle per Part 2's "Build" steps, or `fastlane internal` from Part 3, section 7.
- [ ] Upload to the **Internal testing** track first, not straight to Production — the same build then moves forward one track at a time.

### 3. Promote through tracks

Unlike the Apple side, where the same uploaded build is simply selected into the App Store version page, Play Console has an explicit **Promote release** action that moves the exact same AAB from one track to the next, with no re-upload:

- **Internal testing**: no Google review, available to the tester list immediately (Part 2).
- **Closed testing** (optional for this organization account, per Part 2): a closer preview of review with a defined tester list.
- **Production**, with a **staged rollout**: start at a modest percentage (Part 2 suggests 20 percent) rather than 100 percent immediately, watch for crashes or bad reviews, and increase the percentage over the following days — Google's equivalent of Apple's Phased Release for Automatic Updates (Apple checklist, Part 10), except here it applies to the very first release too, not just updates to an existing install base.

### 4. Review and rejection handling

- [ ] The first Production submission (and any submission with a policy-sensitive change) goes through Google's review before going live, even on a staged rollout.
- [ ] If rejected under the Payments policy, appeal from the Policy status page in Play Console, citing the physical-service argument and the points in Part 1a; if rejected under Minimum Functionality, list the native features actually in the build (Part 1b). Google's appeal turnaround tends to run slower and less conversational than Apple's Resolution Center — budget more time for it, and don't treat silence after a few days as a final answer.

### 5. After approval

- [ ] Finish the staged rollout to 100 percent once it looks stable.
- [ ] Set `mobile-app.android-store-url` in the production `application.yml` and restart, so the `/get-app` QR codes send Android phones to Google Play (Part 2's closing note).
- [ ] Watch Play Console's Android vitals and user reviews for the first several days.
- [ ] Every future web UI change reaches app users only through a new build, a version bump, and another trip through the tracks — plan changes to the shared UI accordingly, the same closing point as the Apple checklist's Part 10.
