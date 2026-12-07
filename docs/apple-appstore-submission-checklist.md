# Apple App Store Submission Checklist

The complete path from the current code base to the JukeANator iPhone app being live on the App Store, followed by the write-ups to give App Review. The Android equivalent is [google-appstore-submission-checklist.md](google-appstore-submission-checklist.md). Background on the Capacitor wrapper is in [MobileApp.md](MobileApp.md), and on payments in [WebPaymentsWithBraintree.md](WebPaymentsWithBraintree.md) and [per-location-accounts.md](per-location-accounts.md).

A reusable, platform-only summary of the whole procedure (accounts, Capacitor, Codemagic, TestFlight, submission) is [ios-app-store-master-checklist.md](ios-app-store-master-checklist.md).

Items marked (done) are already in the code base. Apple's guideline numbers are cited as of November 2026; confirm the current wording at developer.apple.com/app-store/review/guidelines before submitting.

**Where it stands (2026-12-07):** the Apple Developer membership is active, and all Apple account steps are done: Team ID, EU trader status, App ID, app record (Apple ID 6844036861) and the App Store Connect API key (Part 12). Codemagic has the API key integration, an Apple Distribution certificate and the App Store profile (Part 11, section 5). The first signed build (commit 5149fc1) was built by Codemagic, uploaded, and processed in TestFlight as build 1. The internal group "JukeANator testers" receives every new build automatically, and the app was installed through TestFlight on a housemate's iPhone, where it opened and appeared to work. Next: thorough testing on an iPhone (Part 2, "Test on real iPhones"), then the store listing (Parts 5 to 9) and submission.

---

## Part 1: The case for approval

App Review will ask two questions about this app. The answers below are written to be pasted into App Store Connect, under App Review Information, Notes, and adapted as the app changes.

### 1a. Why song credits are paid through Braintree and not In-App Purchase

Guideline 3.1.1 requires In-App Purchase for digital content and features used inside the app. Guideline 3.1.3(e), "Goods and Services Outside of the App", says that purchases of physical goods or services consumed outside the app must use a payment method other than In-App Purchase. JukeANator's credits fall under 3.1.3(e):

- **The service is physical and happens at a venue.** A credit pays for a song to be played by a physical jukebox installed at a bar, restaurant or pool hall, through that venue's own sound system. The patron hears it in the room, not on the phone.
- **Credits are tied to one location.** Credits are bought for the location the patron has selected, and that location has one jukebox. The purchase screen says "Credits for *Location*. They can be used only at this location.", and the receipt email says the same. Credits cannot be used at any other location, transferred to another user, or exchanged for anything else.
- **Nothing digital is unlocked.** Credits do not stream, download or play music on the phone, and do not unlock any feature of the app. Browsing, search, playlists and favorites are free. Credits are spent only to add a song to that jukebox's queue (or to move it up).
- **It is the same service as the coin and card slot.** The same jukebox takes cash in its bill acceptor and cards in its own card reader (Nayax). Each Add Funds purchase is recorded in that location's financial ledger in the same way as a swipe on the card reader, and the bar owner is paid from it in the same way.
- **The jukebox can require the patron to be there.** A venue can turn on a geo-fence, so a song can be queued only from a phone that is at the venue (Part 1b).

**Suggested App Review note:**

> JukeANator is the companion app for JukeANator jukeboxes: physical jukeboxes installed at bars, restaurants and pool halls. A patron selects the venue they are at, browses that jukebox's music library, buys song credits for that venue, and picks songs. The jukebox then plays them through the venue's sound system.
>
> Song credits are a payment for a physical service delivered at the venue. They are bought for one venue, can be used only on that venue's jukebox, and are spent only to queue songs on it. They do not stream, download or play any music on the device, and do not unlock any content or feature in the app. Under guideline 3.1.3(e), payments for services consumed outside the app use a payment method other than In-App Purchase, so we process them with Braintree (PayPal). Every purchase is validated by our server before any credits are granted, and is recorded in the venue's accounting alongside the jukebox's cash and card revenue.
>
> The attached video shows the whole flow at a real venue: selecting the venue, buying credits, picking a song, the song appearing in the jukebox's queue, and the jukebox playing it.
>
> Demo account: (email) / (password). The demo account is set up for the location "(demo location name)", which is not geo-fenced, so it can be used away from the venue.

**Wording to avoid,** because it weakens the 3.1.3(e) argument:
- "wallet", "balance top-up", "coins" or "currency" for credits. "Song credits" or "song plays" are the right terms.
- "Music streaming" or "music player" in the listing or the notes.
- A purchase screen that does not name the venue.

### 1b. Why the app is more than a website in a wrapper

Guideline 4.2 ("Minimum Functionality") rejects apps that are only a repackaged website. The app is built with Capacitor, so its screens come from the same code as the Web/Mobile UI. The case rests on what the app does on the phone that the website cannot, or cannot do as well. Each item below says whether it is in place today. **The items marked "to build" are what will carry the 4.2 argument, so build at least the first three before the first submission.**

- **GPS location for the geo-fence (in place in the web code; iOS permission text added).** A venue can require patrons to be at the venue to queue songs. The app reads the phone's GPS position when a song is queued, and sends it with the request, and the server checks it against the venue's location (`GeoFenceController`). This keeps remote users from taking over a bar's jukebox. Today this uses the WebView's location access; the native Capacitor Geolocation plugin is the better choice in the app (more accurate, with a proper permission prompt).
- **Scanning the QR code on the jukebox (to build).** Each jukebox shows a QR code. Scanned with the app's camera scanner (for example `@capacitor-mlkit/barcode-scanning`), it should select that venue directly. Today the printed QR code points at the generic `/get-app` address; a per-location code (for example `/get-app?location=<id>`) plus scanner support in the app is needed.
- **Nearby venues (to build).** Sort the location picker by distance from the phone's GPS position, so the venue the patron is in appears first.
- **Voice search (built; iOS permission texts added).** A microphone button inside the search bar turns speech into a search, using Apple's own speech recognition through a native plugin. Safari's speech interface is not available to pages inside the app's WebView, so this is a native feature. See "Voice search" below.
- **Mobile keyboard for search (in place).** The search screen uses a search-type field, so the phone shows its search keyboard with a Search key (`enterkeyhint="search"`), and the phone keyboard's own dictation key works in it. The search box on the home screen is a plain text field and should get the same attributes.
- **Push notifications (to build).** For example "Your song is up next at *Venue*" and "Your song is playing now". The server already knows the moment each song starts (the live queue events), so this needs the Capacitor Push Notifications plugin, Apple Push Notification service keys, and a sender on the server.
- **Live queue and now playing (in place).** The app keeps a live connection to the server and shows the jukebox's queue, the song playing and the patron's credit balance changing in real time.
- **Haptics (to build, small).** A short vibration when a song is queued or a purchase succeeds (Capacitor Haptics).
- **Opening email links in the app (to build).** Universal Links so the account verification link opens the app instead of Safari.
- **Native payment sheets (to verify).** Card entry works in the WebView. PayPal, Venmo and Google Pay switch to other apps or pop-up windows, so they may need native handling in the app, and Venmo cannot run inside a WebView at all; hide any method that does not work in the app before submitting. Apple Pay stays switched off (`APPLE_PAY_ENABLED = false`) until an Apple Pay merchant ID is set up.
- **Playing media on the phone (future, not implemented).** A later version is planned to play the patron's own media files on the phone. This would be a further native capability (background audio, the lock-screen player). Keep it completely separate from credits: credits must never pay for anything played on the phone, or the 3.1.3(e) argument above no longer holds.

**Suggested App Review note (add to the note in 1a):**

> The app uses the device's location to confirm that a patron is at the venue before queueing a song on a venue's jukebox (venues can turn this on to stop remote users controlling their jukebox), scans the QR code on the jukebox to connect to it, sorts venues by distance, supports voice search through the device's speech recognition, and sends a notification when the patron's song is about to play. The music library, queue and now-playing information update live from the jukebox.

Edit this note so that it lists only what the submitted build actually does. A reviewer who tries a listed feature and finds it missing will reject the app.

### Voice search

- **How it works.** A thin-line microphone sits at the right end of both search bars, on the home screen and on the search screen (`app.js`, "Voice search"; styles `.voice-search-btn` in `style.css`). Tapping it starts listening: the microphone turns orange inside a softly pulsing ring, the field reads "Listening…", and the words fill in as they are recognized. When the patron stops talking (about 1.5 seconds of silence), the search runs. Tapping the microphone again stops listening without searching and keeps the words heard so far. The home screen's microphone opens the search screen already listening.
- **Native in the app.** Inside the app it uses the phone's own speech recognizer through `@capacitor-community/speech-recognition` (in `mobile/package.json`). The UI is plain script with no bundler, so `app.js` calls the plugin through Capacitor's native bridge (`Capacitor.nativePromise` and `Capacitor.addListener`). The button appears only when the plugin is installed in the build.
- **In browsers.** Chrome, Edge and Safari use their built-in speech recognition (the Web Speech API). Browsers without it, such as Firefox, show no button. The phone keyboard's own dictation key works in the search field everywhere.
- **iOS permission texts (added 2026-12-04):** `NSMicrophoneUsageDescription` and `NSSpeechRecognitionUsageDescription` in `mobile/ios/App/App/Info.plist` (see the build checklist below). Without them iOS ends the app the first time the microphone is tapped. iOS asks the patron for both permissions on the first tap.
- **iOS plugin version.** The iOS project uses Swift Package Manager (Part 11), and `@capacitor-community/speech-recognition` 7.0.1 has no `Package.swift`: `npx cap add ios` warns "does not have a Package.swift" and leaves the plugin out of the iOS build, so the microphone button would not appear on iPhones. Version 8.0.0 (for Capacitor 8) adds `Package.swift` and keeps the same methods and events `app.js` uses (`available`, `checkPermissions`, `requestPermissions`, `start`, `stop`, `partialResults`, `listeningState`). Upgraded on 2026-12-04 (`npm.cmd install @capacitor-community/speech-recognition@^8.0.0` in `mobile`, then `npm.cmd run sync`); `mobile/ios/App/CapApp-SPM/Package.swift` now lists `CapacitorCommunitySpeechRecognition`. The upgrade changes the Android build too, but the Android retest is deliberately deferred while the iPhone app is the priority. The Android app already in Google Play internal testing (release 1.0, `versionCode` 1, 2026-11-26) was built with 7.0.1 and its voice search works, so testers are not affected. Retest voice search on Android before the next Android upload (`versionCode` 3), which is the first Android build to include 8.0.0 (Google checklist, Part 2, "App features"). The iOS package points into `mobile/node_modules`, so a cloud build must run `npm ci` in `mobile` before building (Part 11). The same applies to every later plugin change (for example `@capacitor/preferences`, added for persistent sign-in): run `npm.cmd install` in `mobile` (not the repository root) before `npm.cmd run sync`, on this PC and on any other checkout after pulling the change, and commit the updated `mobile/package.json` and `mobile/package-lock.json`, since `npm ci` installs exactly what the lock file lists.
- **iOS listening does not stop on its own,** so `app.js` stops it after 1.5 seconds without new words, after 7 seconds if nothing is said, and after 15 seconds at most.

---

## Part 2: Checklist

### Accounts and agreements

- [ ] (done) Get a D-U-N-S number for the company. It was used for the Google Play organization account; check that Apple's lookup tool finds it (Part 12, section 1).
- [ ] (done 2026-12-07: submitted 2026-12-05, enrollment ID P7M7327R67; accepted 2026-12-06; license agreement accepted, 99 USD paid and membership active 2026-12-07) Enroll in the Apple Developer Program as an organization (99 USD per year, developer.apple.com). Step by step in Part 12.
- [ ] In App Store Connect, accept the agreements under Business. The Paid Apps agreement is not needed for a free app with no In-App Purchase.
- [ ] Ask App Review about the payment model before building the submission: send the 1a note, with the video if it exists, through the App Review contact form, and keep the answer in writing.

### Server (production)

- [ ] (done) CORS allows the app origin `capacitor://localhost` (`SecurityConfig`, `app.cors.allowed-origins`).
- [ ] (done in code) Credits are tied to one location (V2 migration). Deploy it to production, after refunding or voiding any real test purchases in Braintree.
- [ ] Production Braintree credentials are set on the production server, and `braintree.environment` is `production`.
- [ ] A demo location for the reviewer: a real jukebox (or a slave that stays connected) with music, no geo-fence, and credits on the demo account at that location.
- [ ] The privacy policy (`https://www.jukeanator.com/privacy_policy.html`) mentions location, microphone and speech use (once those are used) and the payment processor.
- [ ] A support page or address that works (App Store Connect requires a support URL).

### App features (Part 1b)

- [ ] Native geolocation: add `@capacitor/geolocation` and use it in `getGeoPosition()` when running in the app.
- [ ] QR code scanning of the jukebox, and per-location QR codes.
- [ ] Location picker sorted by distance.
- [ ] (done in code) Voice search. The `Info.plist` texts are in; test it on an iPhone.
- [ ] Push notifications for "your song is up next".
- [ ] Haptics on queue and purchase.
- [ ] The home-screen search box uses `type="search"` and `enterkeyhint="search"`.
- [ ] Consider renaming the "Add Funds" tab to "Buy Song Credits": "funds" suggests a wallet.

### Build on the Mac (or from Windows with a cloud build service)

- [ ] (done, 2026-12-05, Codemagic) A Mac with a current macOS and Xcode (Apple requires uploads from a current Xcode), or a cloud build service (Part 11 covers working from Windows). Codemagic builds on its own Macs with the latest Xcode; its unsigned compile check of `mobile/ios` succeeded on 2026-12-05.
- [ ] (done, 2026-12-04, from Windows) From `mobile`: `npm install`, `npx cap add ios`. This generated `mobile/ios`, a Swift Package Manager project with no `Podfile`. Commit `mobile/ios`. On a Mac, `npm run ios` then syncs and opens it in Xcode.
- [ ] (done, 2026-12-04) Upgrade `@capacitor-community/speech-recognition` to 8.0.0 so voice search is included in the iOS build (see "Voice search" above). The Android retest is needed only before the next Android upload; the Android test release already out uses 7.0.1.
- [ ] (done, 2026-12-04) `npm run assets -- --ios` for the icons and splash screens.
- [ ] Xcode, Signing and Capabilities: select the team. Bundle ID `com.jukeanator.app` (permanent once uploaded).
- [ ] Capabilities: Push Notifications (when push is built), Associated Domains (when Universal Links are built).
- [ ] (done for location, microphone and speech, 2026-12-04) `Info.plist` usage strings, one for each permission the build uses, written in terms of what the patron gets. The location text leaves out "show nearby venues" until that feature is built; add it back then.
  - `NSLocationWhenInUseUsageDescription`: for example "JukeANator uses your location to confirm you are at the venue when you queue a song, and to show nearby venues."
  - `NSCameraUsageDescription`: for example "JukeANator uses the camera to scan the QR code on a jukebox."
  - `NSMicrophoneUsageDescription` and `NSSpeechRecognitionUsageDescription`: for voice search.
- [ ] (done, 2026-12-04) `ITSAppUsesNonExemptEncryption` set to `NO` (the app only uses standard HTTPS), so App Store Connect does not ask about export compliance on every build.
- [ ] Privacy manifest (`PrivacyInfo.xcprivacy`): Capacitor and each plugin ship their own; add the app's own if Xcode reports missing required-reason API declarations when archiving.
- [ ] Set the version and build number (increase the build number for every upload).

### Test on real iPhones

- [ ] Sign up, email verification, sign in, sign out, password change, Delete Account (guideline 5.1.1(v) requires in-app account deletion; done).
- [ ] Select a location; browse, search (keyboard Search key, keyboard dictation, and the microphone button: allow and refuse the permissions, a short and a long phrase, tapping the microphone again to stop); queue a song; see it in the live queue.
- [ ] Geo-fence at a fenced location: the location prompt appears with the usage string; queueing works at the venue and is refused away from it; a refused permission gives a clear message.
- [ ] Add Funds with each payment method that will be offered (card first). Hide the rest. Check that the receipt email arrives and names the location.
- [ ] Credits bought at one location do not show or work at another.
- [ ] Rotation, small and large iPhones, dark surroundings (the UI is dark), poor network (an offline location gives a clear message).
- [ ] TestFlight: upload a build (Product, Archive, Distribute App on a Mac, or the cloud build service's upload step, Part 11) and test it through TestFlight on at least one other person's phone. Upload and install done 2026-12-07: build 1 from Codemagic, installed on a housemate's iPhone through a forwarded internal invitation; it opened and appeared to work. The checks above are still to do on that phone. Apple requires no minimum number of testers; this testing is for our own confidence.

### App Store Connect listing

- [ ] App name, subtitle, description and keywords. Describe a jukebox remote for venues; do not use "streaming".
- [ ] Category: Music (primary), Entertainment (secondary).
- [ ] Screenshots for the required iPhone sizes (6.9-inch at least), showing the venue picker, the location notice on the purchase screen, the queue and now playing.
- [ ] Privacy policy URL and support URL.
- [ ] App Privacy questionnaire. Data linked to the user: email address, name, purchase history, and precise location when the geo-fence is used. Location is used for app functionality, not tracking. The app does no tracking.
- [ ] Age rating questionnaire. Venues include bars, so answer the alcohol references question honestly; music lyrics may need "infrequent mature themes" or similar.
- [ ] Price: free.
- [ ] App Review Information: the notes from Part 1, the demo account, a contact phone number, and the video (attach, or link to it in the notes).
- [ ] The video (about 1 to 2 minutes, filmed at a venue): select the venue (or scan its QR code), buy credits (show the location notice), pick a song, show it in the jukebox's queue on its screen, and show the jukebox playing it.

### Submit and after approval

- [ ] Submit for review. If rejected under 3.1.1, reply in the Resolution Center citing 3.1.3(e) and the points in 1a; if rejected under 4.2, list the native features the build uses.
- [ ] After approval, set `mobile-app.ios-store-url` in the production `application.yml` and restart, so the `/get-app` QR codes send iPhones to the App Store.
- [ ] Every web UI change reaches app users only through a new app build and review.

---

## Part 3: Dev env setup (new Mac)

A one-time setup for a Mac that has never built this project before: a brand-new iMac, macOS Sonoma 14.8.4, nothing installed yet. The Android app is already built on the Windows PC and in Google Play internal testing (release 1.0, `versionCode` 1, since 2026-11-26), so this is only the iOS/Xcode side of things (background in [MobileApp.md](MobileApp.md)). "Install Xcode" below covers what was listed as two separate items, since it's one install. The CocoaPods lines are kept for reference only: the generated iOS project uses Swift Package Manager (see step 4).

A Mac is optional. Part 11 describes building and uploading from Windows with a cloud build service, and what a Mac is still useful for.

### 1. Install Homebrew, then git

A fresh macOS install has no package manager and, depending on the macOS version, no `git` on the path. Get [Homebrew](https://brew.sh) first; it makes the rest of this list (git, Node, CocoaPods) one-line installs, and it's also how most of this ecosystem expects to be installed on a Mac.

```
/bin/bash -c "$(curl -fsSL https://raw.githubusercontent.com/Homebrew/install/HEAD/install.sh)"
```

Homebrew's installer offers to install the Xcode Command Line Tools if they're missing, and accepting that gives a working `git` immediately. If it doesn't prompt, or to get the latest git:

```
brew install git
git --version
```

### 1a. Intel Macs: without Homebrew

Homebrew's own installer refuses to run on Intel with "Homebrew on macOS is only supported on Apple Silicon processors!" — current Homebrew has dropped Intel support. If this Mac's chip is Intel, not Apple Silicon (Apple menu > About This Mac shows the chip), skip Homebrew and install git, Node and CocoaPods directly instead. Everywhere below that says `brew install …`, use the matching line here instead:

- **git:** installing the Xcode Command Line Tools gives a working git with no Homebrew involved:
  ```
  xcode-select --install
  git --version
  ```
- **Node and npm:** download the macOS installer (the `.pkg`, Intel/x64 build) from [nodejs.org](https://nodejs.org) and run it, or use [nvm](https://github.com/nvm-sh/nvm) (its install script doesn't need Homebrew):
  ```
  curl -o- https://raw.githubusercontent.com/nvm-sh/nvm/v0.40.1/install.sh | bash
  nvm install 22
  node -v
  npm -v
  ```
- **CocoaPods:** macOS ships Ruby, and CocoaPods installs straight from it with no Homebrew:
  ```
  sudo gem install cocoapods
  pod --version
  ```

If this Intel path turns into a long chain of workarounds — some Capacitor plugins and Xcode tooling increasingly assume Apple Silicon — buying a current Apple Silicon Mac (even a base M1) and running the Homebrew path above is the simpler route; it's worth weighing against the time spent fighting the Intel path.

### 2. Create SSH keys for GitHub

The repo's remote is set up for SSH (`git@github.com:fctdm02/jukeanator-engine.git`), so this Mac needs its own key added to the `fctdm02` GitHub account.

```
ssh-keygen -t ed25519 -C "tmyers1@yahoo.com"
```

Accept the default file location (`~/.ssh/id_ed25519`) and set a passphrase. Then add it to the ssh-agent and the macOS keychain, so it survives reboots without re-entering the passphrase:

```
eval "$(ssh-agent -s)"
```

Add a `~/.ssh/config` with:

```
Host github.com
  AddKeysToAgent yes
  UseKeychain yes
  IdentityFile ~/.ssh/id_ed25519
```

```
ssh-add --apple-use-keychain ~/.ssh/id_ed25519
pbcopy < ~/.ssh/id_ed25519.pub
```

Paste the copied key at GitHub, Settings > SSH and GPG keys > New SSH key. Confirm it works, then clone:

```
ssh -T git@github.com
git clone git@github.com:fctdm02/jukeanator-engine.git
```

### 3. Configure git (identity and a few defaults)

Set the same identity the existing commits use, so authorship on this Mac matches the history (`git log` shows commits as `Tom Myers <tmyers1@yahoo.com>`):

```
git config --global user.name "Tom Myers"
git config --global user.email "tmyers1@yahoo.com"
```

A few defaults worth setting on a new machine, matching how GitHub and most tooling behave today:

```
git config --global init.defaultBranch main
git config --global pull.rebase false
git config --global core.editor "nano"
```

(`core.editor` only matters for commands that open an editor, like `git commit` with no `-m`; swap `nano` for `vim` or `code -w` if VS Code is installed, per item 8.)

### 4. Install Xcode

iOS apps can only be built, signed and uploaded from Xcode on a Mac. Install it from the Mac App Store (it's a large download, several GB, and can take a while on a new machine). The App Store will only offer an Xcode version whose minimum macOS requirement this Mac meets; if that's not the latest Xcode, update macOS first (System Settings > General > Software Update) and re-check, since Apple periodically requires a current Xcode for App Store uploads (see Part 2, "Build on the Mac").

After installing, open Xcode once to accept the license and let it install its additional components, then from the terminal:

```
sudo xcode-select --switch /Applications/Xcode.app/Contents/Developer
sudo xcodebuild -runFirstLaunch
xcodebuild -version
```

In Xcode > Settings > Accounts, sign in with the Apple ID that will enroll in the Apple Developer Program (Part 2, "Accounts and agreements").

CocoaPods is **not needed** for this project. `mobile/ios` was generated by Capacitor 8 with Swift Package Manager (there is no `Podfile`), and Xcode downloads the Swift packages itself the first time the project is opened. Install CocoaPods (`brew install cocoapods`, or the line in 1a on Intel) only if a plugin is added later that supports only CocoaPods, and see Part 11 before doing that.

### 5. Install Node.js and npm

Capacitor's CLI and this project's `mobile` scripts need Node (current LTS, version 22 or newer, per [MobileApp.md](MobileApp.md)):

```
brew install node
node -v
npm -v
```

(On Intel, use the Node line in 1a instead.)

If a different project on this Mac later needs an older Node version, switch to [nvm](https://github.com/nvm-sh/nvm) instead of `brew install node`; not needed for this project alone.

### 6. Install Capacitor and the iOS native project

Capacitor isn't a system-wide install; it's an npm dependency already declared in `mobile/package.json` (`@capacitor/core`, `@capacitor/ios`, `@capacitor/cli`). Installing it means installing the project's dependencies, then adding the iOS platform:

```
cd mobile
npm install
npx cap add ios
```

(Already done from Windows on 2026-12-04; after cloning, `npm install` and `npm run ios` are enough.) That generates `mobile/ios`, which should be committed to git (Capacitor's own recommendation, and what the Android side already does with `mobile/android`). From here, follow [MobileApp.md](MobileApp.md)'s "One-time setup" and "Day-to-day workflow" sections and Part 2's "Build on the Mac" checklist above (icons and splash screens, signing team, bundle ID, `Info.plist` permission strings) rather than repeating them here.

### 7. Install fastlane, and set up TestFlight

[fastlane](https://fastlane.tools) is a command-line tool that automates building, signing and uploading an iOS app, replacing the manual Xcode "Product > Archive > Distribute App" steps in Part 2's "Test on real iPhones" checklist with a single command. It's optional — the manual Xcode flow works fine for occasional uploads — but worth it once uploading a TestFlight build becomes a repeated thing, the way the Android beta already is.

**Install it.** fastlane is a Ruby gem, so it installs the same way regardless of chip:

```
sudo gem install fastlane
```

(`brew install fastlane` also works on Apple Silicon, per Part 1 above, and keeps it updated with the rest of Homebrew; either is fine.)

**Set it up for this project**, from the generated iOS project folder:

```
cd mobile/ios/App
fastlane init
```

`fastlane init` asks for the Apple ID, the app identifier (`com.jukeanator.app`), and whether to let it manage App Store Connect metadata (decline that part — this project's listing is edited by hand per Part 2, "App Store Connect listing"). It creates `mobile/ios/App/fastlane/Appfile` and `Fastfile`; commit both, since they just record this setup, not secrets.

To avoid re-entering an Apple ID password and 2FA code on every upload, use an [App Store Connect API key](https://appstoreconnect.apple.com/access/api) instead (Users and Access > Integrations > App Store Connect API > Generate a key, Developer role is enough for uploads). Download the `.p8` key once — Apple won't show it again — and point fastlane at it in `Appfile`:

```ruby
app_identifier "com.jukeanator.app"
apple_id "tmyers1@yahoo.com"
itc_team_id "..." # App Store Connect team ID, shown in the key's row
```

Keep the `.p8` file itself out of git (store it outside the repo, or add it to `mobile/ios/App/fastlane/.gitignore`); only its path and ID go in `Fastfile`.

**Add a lane that builds and uploads to TestFlight**, in `mobile/ios/App/fastlane/Fastfile`:

```ruby
default_platform(:ios)

platform :ios do
  lane :beta do
    build_app(scheme: "App")
    upload_to_testflight
  end
end
```

Then, after a `npm run ios` sync, a build goes to TestFlight with:

```
fastlane beta
```

**Set up TestFlight itself**, in App Store Connect (My Apps > the app > TestFlight), once a first build has been uploaded (manually or via `fastlane beta`):

- **Internal testing:** add people who already have a role on the App Store Connect team (up to 100) as internal testers. They get the build immediately, no Apple review needed — the fastest way to get it onto a second iPhone for Part 2's "Test on real iPhones" checklist. Done 2026-12-07 with Codemagic instead of fastlane: internal group **JukeANator testers** (TestFlight tab, **+** next to INTERNAL TESTING), automatic distribution on, tester Thomas Myers. Each invitation link works once, for the Apple Account that redeems it; the first one was forwarded to and redeemed on a housemate's iPhone (Part 11, section 5).
- **External testing:** create a group, add testers by email (or share a public TestFlight link, up to 10,000 testers total). The first build sent to an external group needs a one-time, lightweight "Beta App Review" from Apple (usually under a day); after that, new builds in the same group go out without review unless they change significantly. External testing needs a short "What to test" note and the Beta App Description filled in.
- Builds expire from TestFlight after 90 days, so a beta that runs longer needs a fresh upload before then.

### 8. Everything else

- **A code editor.** Not required, but [Visual Studio Code](https://code.visualstudio.com) is the common choice for editing the shared web UI (`src/main/resources/static/app`) alongside Xcode for the native project and signing.
- **An Apple ID for the iPhone used for testing**, and Developer Mode turned on on that phone (Settings > Privacy & Security > Developer Mode) the first time Xcode tries to run a build on it — iOS otherwise refuses to launch unsigned developer builds.
- **The Apple Developer Program enrollment itself** (D-U-N-S number, the 99 USD/year organization enrollment) is a business step, not a machine-setup step; it's tracked in Part 2, "Accounts and agreements" above, and is independent of this Mac.
- **Rosetta 2** is only needed on Apple Silicon Macs for specific Intel-only tools; nothing in this stack (Node, CocoaPods, Xcode) requires it today, so skip it unless something specific asks for it.
- **Java and Maven** (building the Spring Boot server itself, `pom.xml` at the repo root) are not needed just to build the iOS app against the production server — only install them if this Mac will also run the backend locally; see the repo's [README.md](../README.md).

---

## Part 4: Universal Links and push notifications setup

The two "to build" capabilities flagged in Part 1b: opening the email verification link in the app instead of Safari, and "Your song is up next" / "Your song is playing now" notifications. Both are one-time configuration in the Apple Developer portal and Xcode, plus a couple of files on the production server; neither needs anything from Part 3 beyond a working Xcode.

### 1. Universal Links

Goal: tapping `https://www.jukeanator.com/app/?verify=...` in the verification email opens the app directly, instead of Safari.

- [ ] Apple Developer portal, Certificates, Identifiers & Profiles > Identifiers > the `com.jukeanator.app` App ID > turn on the **Associated Domains** capability.
- [ ] Xcode, target > Signing & Capabilities > + Capability > **Associated Domains** > add `applinks:www.jukeanator.com`.
- [ ] Host an Apple App Site Association file on the server at `https://www.jukeanator.com/.well-known/apple-app-site-association` — no file extension, served as `application/json`, no redirect, and reachable without signing in (the Android equivalent, `/.well-known/assetlinks.json`, needed the same carve-out in `SecurityConfig` per [google-appstore-submission-checklist.md](google-appstore-submission-checklist.md)):
  ```json
  {
    "applinks": {
      "details": [
        {
          "appIDs": ["TEAMID.com.jukeanator.app"],
          "components": [
            { "/": "/app/*", "comment": "Open verification and other /app/ links in the app" }
          ]
        }
      ]
    }
  }
  ```
  `TEAMID` is the Apple Developer Team ID, shown on the Membership page of the developer portal.
- [ ] In the app, listen for the link with the Capacitor App plugin (`App.addListener('appUrlOpen', ...)`) and parse the `verify` token from it, so the app finishes sign-in itself instead of showing the link in a browser.
- [ ] Verify with Apple's [AASA validator](https://search.developer.apple.com/appsearch-validation-tool/). iOS caches the file aggressively, so a change may not take effect on a device already testing until it's reinstalled or the OS re-fetches it.

### 2. Push notifications

Goal: a notification when the patron's song is about to play, driven by the live queue events the server already emits (Part 1b).

- [ ] Apple Developer portal, Certificates, Identifiers & Profiles > Keys > create an **APNs Auth Key** (check "Apple Push Notifications service (APNs)"). Download the `.p8` once — Apple shows it only at creation — and note its Key ID and the Team ID.
- [ ] Xcode, target > Signing & Capabilities > + Capability > **Push Notifications**.
- [ ] Install the plugin and sync:
  ```
  cd mobile
  npm install @capacitor/push-notifications
  npx cap sync ios
  ```
- [ ] In the app, request permission and register for a device token only when running in the app (`Capacitor.isNativePlatform()`), following the same native-vs-browser pattern as the speech-recognition plugin in [MobileApp.md](MobileApp.md). Send the token to the server and store it against the user and location.
- [ ] Server sender: since the Android checklist already calls for Firebase Cloud Messaging, upload the same APNs `.p8` key to the Firebase console (Project Settings > Cloud Messaging > Apple app configuration) and send through FCM for both platforms, rather than building a separate direct-to-APNs sender for iOS alone — one server-side integration instead of two.
- [ ] Wire the send into the point where a queued song reaches the front of a jukebox's queue or starts playing (the same live queue events behind the real-time UI).
- [ ] Confirm the exported build's `aps-environment` entitlement is `production` for TestFlight/App Store builds (Xcode sets this automatically with automatic signing, but it's worth checking in the archived `.ipa` if notifications work in development but not on a TestFlight build).
- [ ] Test on a real iPhone. Remote push to the Simulator is possible on current Xcode/iOS but is not a substitute for a real device here.
- [ ] Once both are live, update Part 1b's "to build" labels and the App Review note, and check off the matching lines in Part 2's "App features" checklist.

---

## Part 5: App Store screenshots and video setup

How to actually produce the two visual assets Part 2's "App Store Connect listing" checklist calls for: the screenshots, and the demo video. These are two different things with different requirements — don't conflate them:

- **Screenshots** are public: every App Store visitor sees them on the listing.
- **The demo video** here is the one from Part 1 — a private attachment or link for App Review only, making the 3.1.3(e)/4.2 case. It's not the optional "App Preview" marketing video that can also appear on the public listing (strict device-matched specs, up to 30 seconds, recorded from a real device over USB); that's a separate, later asset this checklist doesn't cover.

### 1. Screenshots

Apple's exact required sizes change periodically (the November 2026 minimum is the 6.9-inch display; confirm the current list in App Store Connect, Media Manager, before uploading, per this doc's standing note about Apple's requirements). The easiest way to get pixel-exact images with no cropping or scaling guesswork:

- **From the Simulator** (no physical device needed): run the app on the specific simulated model that matches the required size (e.g. iPhone 16 Pro Max for 6.9-inch) via `npm run ios` from `mobile`, navigate to the screen, then **File > Save Screen** (or `Cmd+S`) in Simulator. It saves a PNG at the device's exact resolution directly to the Desktop — already the right size for upload, no edits needed.
- **Without a Mac** (Part 11): Windows has no Simulator. Either take the screenshots on a real iPhone running the TestFlight build (side button + volume up), which gives the exact resolution only if the phone is a model of a required size, or rent a cloud Mac for an hour and use the Simulator there.
- **To show the geo-fenced location notice without being at a venue**, use the Simulator's Features > Location menu (or a custom GPX in the Xcode scheme) to set the simulated GPS position to the demo venue's coordinates, rather than waiting until there's physical access to one.
- **Shots to take** (from Part 2): the venue picker, the location notice on the Add Funds / credits screen (naming the venue — this is also evidence for the 3.1.3(e) argument in Part 1a), the live queue, and now playing. Keep the dark UI as-is; it's accurate to how the app looks.
- **Optional polish:** fastlane (installed in Part 3) includes `frameit`, which adds a device bezel around a screenshot — purely cosmetic, not required by Apple. For more screens or future localizations, fastlane's `snapshot` action can drive UI tests across every required device size automatically, but for a handful of hand-picked screens the Simulator's Save Screen is simpler and faster.

### 2. The App Review demo video

Shot list is already in Part 2: select the venue (or scan its QR code once built), buy credits (showing the location notice), pick a song, show it land in the jukebox's queue, show the jukebox playing it. About 1–2 minutes, filmed at a real venue with a real jukebox.

- **Recording it:** use the iPhone's own screen recorder (Control Center > Screen Recording), with the **microphone turned on** (long-press the Screen Recording control to enable it) — this captures the phone's screen *and* the venue's ambient sound, including the jukebox actually playing the picked song, in one take. No extra equipment or app needed.
- **Trimming and exporting:** the Photos app can trim the recording directly on the phone; for more control, AirDrop it to the Mac and use QuickTime Player (already on macOS, no install) — File > Open, then Edit > Trim, then File > Export As (1080p is more than enough; keep the file modestly sized).
- **Attaching it:** App Store Connect's App Review Information has a notes/attachment area with its own size limit (confirm the current limit when submitting, it has changed over the versions). If the exported file doesn't fit, host it somewhere reachable without a password or sign-in — an unlisted YouTube video or a public-link Google Drive/Dropbox file both work — and put that link in the notes instead, as the draft note in Part 1a already assumes ("The attached video shows…" — swap in the link if attaching directly isn't practical).
- **Keep it matched to the build submitted.** If a feature shown in the video (like QR scanning or push notifications from Part 4) isn't in the build being reviewed yet, cut it from the video or re-record once it is — a reviewer who can't reproduce what the video shows is a fast way to a rejection.

---

## Part 6: App Store privacy policy and data safety setup

Apple calls this **App Privacy** (shown to customers as the "privacy nutrition label" on the listing) rather than "Data safety" — that's the Google Play name for the same idea, from [google-appstore-submission-checklist.md](google-appstore-submission-checklist.md). The two should describe the same underlying facts, so anything that changes here should change there too.

### 1. The privacy policy page

The page at [privacy_policy.html](../src/main/resources/static/privacy_policy.html) (`https://www.jukeanator.com/privacy_policy.html`) is already in good shape for this: it covers account info, location for the geo-fence, voice search and where that audio goes, and Braintree/PayPal for payments — the exact items Part 2's "Server (production)" checklist calls for. Two things to keep in sync with it:

- [ ] When push notifications (Part 4) ship, add a line covering the device push token: that it's stored to deliver "your song is up next" notifications, and nothing more.
- [ ] Before submitting, read it against the App Privacy answers below — Apple reviewers compare the two, and a data type declared as collected but never mentioned in the policy (or vice versa) is a common Guideline 5.1.1 rejection reason.

### 2. The App Privacy questionnaire in App Store Connect

My Apps > the app > **App Privacy** (left sidebar) > Get Started. For each data type actually collected, it asks whether it's linked to the user's identity and whether it's used for tracking (Apple's narrow definition: combining it with data from other companies' apps or websites, or sharing it with a data broker — JukeANator does neither, so every "used for tracking" answer here is No, and the App Tracking Transparency prompt and its `Info.plist` string are not needed).

Based on what the server actually stores, matching Part 2's existing summary:

- **Contact Info** — name, email address. Linked to identity: yes.
- **Purchase History** — credit purchases, per location. Linked to identity: yes.
- **Location** — precise location, collected only at geo-fenced locations, only at the moment a song is queued, and not stored (per the privacy policy). Linked to identity: yes. Purpose: app functionality.
- **Identifiers** — the account/user ID. Linked to identity: yes.
- **Audio Data** — worth a deliberate No here: voice search audio goes to Apple's own on-device/cloud speech recognizer, never to the JukeANator server (the privacy policy is explicit about this), so it is not data this app collects.
- **Financial Info** — double-check this one rather than assuming: Braintree, not the server, holds full card numbers, but if a saved card's brand and last four digits are stored server-side for the Payment Methods screen, that's arguably "Other Financial Info" under Apple's categories and should be declared, even though it's not sensitive. Decide this deliberately rather than leaving it off by default.
- Everything else (Health, Financial Info beyond the above, Sensitive Info, Contacts, User Content, Browsing/Search History sent off-device, Diagnostics shared with Apple, etc.) — Data Not Collected, unless something is added later that changes this.

### 3. Keep it current

The App Privacy answers are per-version-submission in effect — Apple expects them kept accurate as the app changes, and a build that starts collecting something new (push tokens, QR-scanned location IDs) needs the questionnaire revisited before that version goes out, not after. Add a line to Part 4 and any future native-feature work reminding to check back here.

---

## Part 7: Age rating and export compliance setup

Two separate questionnaires in App Store Connect, both quick to fill out, both easy to get honestly wrong for a bar jukebox app. Confirm the current location and wording of each in App Store Connect before submitting, since Apple has moved both of these around between UI versions.

### 1. Age rating

Apple's current Age Ratings flow asks about a set of content descriptors, each rated by frequency (None / Infrequent or Mild / Frequent or Intense), and derives the public age band — plus the per-territory ratings boards it maps to (ESRB-style in the US, PEGI-style in the EU, USK in Germany, and so on) — from the combined answers. Answer it once, carefully, since everything downstream is generated from it. Set it in App Store Connect under the app's App Information / Age Rating section.

The two descriptors actually relevant to this app:

- **Alcohol, tobacco, or drug use or references.** Venues are bars, restaurants and pool halls, and the app names and shows them — this is at least "Infrequent/Mild", possibly more depending on how explicitly the listing or screenshots reference drinking. Part 2's listing checklist already flags this ("answer the alcohol references question honestly"); this is where that answer actually goes.
- **Mature/suggestive themes or language, via the music library.** The patron picks from a general music library that isn't curated or filtered for explicit content — if the catalog includes tracks with explicit lyrics and there's no filter or parental control in front of it, that pushes the age band up (the old system called this "frequent/intense mature themes" territory, per Part 2's note). Decide this based on what's actually in the library today rather than defaulting to the lowest rating; if explicit-content filtering is ever added as a feature, this answer should be revisited and likely lowered.
- Everything else Apple asks about (gambling, contests, unrestricted web access, user-generated or unmoderated content, horror/violence) is No for this app — the WebView only loads the app's own UI, and there's no chat, forum or similar between patrons.

### 2. Export compliance

Apple asks, on every upload, whether the app uses encryption, because of U.S. export control law (EAR) around cryptographic software — not an Apple-specific rule. The app only uses standard HTTPS/TLS through the OS's own networking (no custom or proprietary cryptography is implemented in the app itself), which qualifies for the export exemption under License Exception ENC for apps using only standard, publicly-available encryption — the same exemption essentially every app that merely talks HTTPS relies on, and it needs no annual self-classification report or filing with BIS, unlike apps that ship their own crypto implementation.

Declare that once in `Info.plist`, so App Store Connect stops asking on every single upload (Part 2's "Build on the Mac" checklist already has this item):

```xml
<key>ITSAppUsesNonExemptEncryption</key>
<false/>
```

If this is ever missing or set wrong, App Store Connect will ask the encryption question again on the next upload (Export Compliance Information) instead of using the `Info.plist` answer automatically — if that happens, answer "No" to using encryption beyond what's exempt (standard HTTPS), which is accurate as long as nothing in the app later adds its own encryption (for example, end-to-end encrypting a feature locally) without revisiting this.

---

## Part 8: App Store Connect agreements and banking/tax setup

This section's main point is what's *not* needed. Most guides to this screen assume a paid app or one with In-App Purchase, which this one deliberately isn't — Part 1a's whole case is that song credits are paid through Braintree, outside Apple's purchase system. That choice changes what belongs here. Everything below lives in App Store Connect under Business > Agreements, Tax, and Banking.

### 1. What actually applies to a free app with no In-App Purchase

- [ ] **Apple Developer Program License Agreement.** Accepted automatically as part of enrolling the organization (Part 2, "Accounts and agreements"). Whoever completed that enrollment is the **Account Holder** — the one person who must personally re-accept it if Apple updates the agreement later (it prompts in App Store Connect when this happens; don't ignore that banner, nothing can be submitted while it's outstanding).
- [ ] **Paid Applications Agreement: leave it unset.** This is the one that normally asks for banking details and a tax form (W-9 for a US entity), and it's only required for apps that charge a price or sell something through In-App Purchase. Since this app is free with no IAP, don't fill in banking or tax information just because the screen offers to collect it — there's nothing for Apple to pay out, and entering it doesn't help anything ship faster.
- [ ] If App Store Connect ever blocks a submission citing the Paid Applications Agreement, treat that as a signal to double-check nothing slipped into using IAP (for example, Apple Pay getting flagged as a purchase mechanism even though `APPLE_PAY_ENABLED = false` per Part 1b) rather than filling out banking info to silence it.

### 2. The EU "Trader" declaration (applies even though the app is free)

Separately from the Paid Applications Agreement, the EU's Digital Services Act requires every developer distributing in the EU to declare **Trader** or **non-trader** status, regardless of whether the app itself charges anything through Apple — it's about whether the developer sells goods or services at all, not specifically whether Apple processes the payment. Since song credits are a real paid service, sold to whoever is in front of a jukebox, "Trader" is almost certainly the honest answer here if the app is available in EU territories at all (consistent with treating credits as a real transaction in Part 1a, not a free feature). This declaration lives on the same Agreements, Tax, and Banking page; confirm the current wording and location, since Apple added this relatively recently and has moved it since.

### 3. If In-App Purchase is ever added for something else later

Only relevant if a future unrelated feature (not song credits — that stays on Braintree per Part 1a) ever needs real IAP, for example a cosmetic app feature:

- The Paid Applications Agreement would need signing by the Account Holder.
- A U.S. business bank account for Digital Jukebox Technologies, LLC, added under Banking (routing and account number; name on the account must match the legal entity on file).
- A tax form — a W-9 for a US LLC — filled out under Tax Forms.
- None of this blocks or benefits the current submission; don't set it up speculatively.

### 4. Account roles

Worth adding at least one other **Admin** under Users and Access, even with one person doing the work — the Android checklist's own history (an old personal developer account that was closed for inactivity and could never be recovered, see [google-appstore-submission-checklist.md](google-appstore-submission-checklist.md)) is a reminder that a single point of failure on an account that can't be transferred is a real risk, not a hypothetical one.

---

## Part 9: App Store Connect listing and marketing setup

Part 2's "App Store Connect listing" checklist names the fields to fill in; this fills in how to actually fill them in well, and a few optional marketing levers beyond the required minimum.

### 1. Name, subtitle, keywords and description

- **App name** (30 characters) and **subtitle** (30 characters, shown right under the name). Apple indexes both of these for search, along with the separate 100-character **keywords** field — so don't waste keyword characters repeating a word already in the name or subtitle, it's indexed either way. "JukeANator" as the name, with the subtitle doing the explaining ("Jukebox remote for bars & venues" or similar) uses the space better than a second generic word.
- **Keywords:** comma-separated, invisible to the customer, 100 characters total. Think about what a patron actually searches — "jukebox", "bar jukebox", "song request", "digital jukebox", "play music bar" — rather than restating the name. Keep "streaming" out of both this field and the description, consistent with Part 1a's "wording to avoid" (App Review reads the listing too, and inconsistent wording there undercuts the 3.1.3(e) argument).
- **Promotional text** (170 characters) is the one listing field that updates instantly with no new build and no review — a good place for something timely ("Now live at [Venue Name]") that would otherwise need a whole version bump to change.
- **Description** (4000 characters): the full pitch, same vocabulary as Part 1a and the App Review notes — "song credits", the venue-by-venue framing, no "wallet" or "streaming".
- **Copyright field:** the legal entity's name, e.g. "2026 Digital Jukebox Technologies, LLC" — matches what's on file from the D-U-N-S/organization enrollment in Part 2.
- **Support URL** (required) and **marketing URL** (optional) are different fields — support needs to actually work (a page or contact that resolves), per Part 2; marketing can just point at jukeanator.com's homepage, or be left blank.

### 2. Category and the app icon

- Category: Music (primary), Entertainment (secondary) — already decided in Part 2.
- The App Store listing's 1024×1024 icon is **not** a separate manual upload — since iOS 11 / Xcode 9, App Store Connect pulls it straight from the build's own App Store icon slot in the asset catalog. That's already handled by `npm run assets -- --ios` in [MobileApp.md](MobileApp.md); nothing extra to do here beyond making sure that icon has no transparency and no rounded corners baked in (Apple applies the corner mask itself — a pre-rounded icon shows a visible seam).

### 3. Price and availability

- Price: Free (tier 0), per Part 2.
- Availability (which countries the app is sold in) is worth deciding deliberately rather than defaulting to every territory: the jukeboxes themselves are physical hardware in specific venues, so there's no benefit to being listed in a country with no venues yet, and narrowing to the countries that actually have (or will soon have) a jukebox sidesteps the EU Trader question from Part 8 until it's actually relevant. Start with the United States and widen later as venues do.

### 4. App Review Information, beyond the notes

Part 2 already covers what goes in the notes (the Part 1 write-up, demo account, video). Two details worth getting right the first time: the contact **phone number** should be one that's actually answered — reviewers occasionally call rather than email — and "Sign-in required" should be turned on with the demo account's credentials entered directly in the fields provided, not only pasted into the free-text notes, so automated and human review both find it.

### 5. Marketing extras (optional, not needed for the first submission)

- **In-App Events:** App Store Connect can promote time-boxed events (a livestream, a sale, a season). Nothing here fits that shape today, but a venue launch ("Now live at [Venue]") could later use it.
- **Custom Product Pages / Product Page Optimization:** lets different ad traffic land on different screenshots or icons, or A/B-tests them automatically. Worth revisiting once there's enough install traffic to make a test meaningful — not before the first release.
- **Apple Search Ads (Basic):** a pay-per-install, keyword-targeted ad product aimed at exactly this kind of local/venue search ("jukebox near me"). Optional, and only worth setting up after the app is live and the listing itself is settled — advertising a listing that's still changing wastes spend.

### 6. "What's New" text, going forward

Every future version submission needs release notes text, shown as "What's New in This Version". The very first submission can keep it minimal ("Initial release."); later ones are a good habit to write honestly (a real changelog helps TestFlight-to-production patrons understand what changed), but none of this blocks the first submission.

---

## Part 10: Final submission and release checklist

Submission day. This assumes everything in Parts 1 through 9 has already been done at least once — it's the pass that pulls them together in order, not a restatement of their detail.

### 1. The day before

- [ ] Accounts and agreements in order: organization enrolled, agreements accepted (Part 2, Part 8).
- [ ] A TestFlight build tested end to end on a real iPhone (Part 2, "Test on real iPhones"), including anything from Part 4 (Universal Links, push) that's shipping in this version.
- [ ] Screenshots and the App Review video ready (Part 5).
- [ ] Privacy policy live and matching the App Privacy answers (Part 6).
- [ ] Age rating and export compliance set (Part 7).
- [ ] Listing text — name, subtitle, keywords, description, category, price, availability — finalized (Part 9).
- [ ] Production server deployed with whatever this version depends on: CORS for the app origin, the credits-per-location migration, production Braintree credentials (Part 2, "Server (production)").

### 2. Archive, upload, and attach the build to a version

- [ ] Bump the version and build number (Part 2 already flags increasing the build number on every upload).
- [ ] Archive and upload — Xcode's Product > Archive > Distribute App, `fastlane beta` from Part 3, or the cloud build service from Part 11. **This is the same build that went to TestFlight**, not a separate production artifact: unlike Google Play's track-promotion model (internal/closed/open to Production), there's no "promote a track" step in App Store Connect. Once the uploaded build finishes processing (shown under the app's TestFlight tab, usually minutes to a few hours), go to the App Store tab, open the version (e.g. 1.0), and select that same build under "Build" — reusing the exact binary already tested, rather than uploading a new one for the submission itself.
- [ ] App Review Information double-checked one more time (Part 9, section 4): the Part 1 notes, the demo account entered in the actual Sign-In fields (not just pasted into the notes), a phone number that's answered, and the video attached or linked.

### 3. Release setting

Choose how the approved build goes live, under the version's "App Store" distribution options:

- **Manual release** (recommended for this first submission): once approved, it sits ready until someone hits "Release This Version" — lets release day line up with actually having `mobile-app.ios-store-url` set and the QR codes live, rather than the app going public before anything points at it.
- **Automatic release:** goes live the moment Apple approves it, no further action.
- **Scheduled release:** goes live at a chosen date and time.
- [ ] **Phased Release for Automatic Updates** (optional, from the second release onward only — there's no existing install base for the first one to phase in): rolls an update out to a growing percentage of existing users over 7 days, the same idea as the staged rollout already used on the Android side (per [google-appstore-submission-checklist.md](google-appstore-submission-checklist.md)).

### 4. Submit, and while it's in review

- [ ] Submit for Review.
- [ ] Review typically takes roughly a day but varies; don't schedule a launch announcement tightly against it.
- [ ] If rejected, Part 1 exists for exactly this: reply in the Resolution Center citing 3.1.3(e) for a 3.1.1 (In-App Purchase) rejection, or listing the native features actually in the build for a 4.2 (Minimum Functionality) rejection. A metadata-only fix — wording, a screenshot, an App Review note — can usually be resubmitted without a new build; a code fix needs a new build, a version bump, and another pass through TestFlight testing first.

### 5. After approval

- [ ] If Manual release was chosen, hit Release This Version when actually ready.
- [ ] Set `mobile-app.ios-store-url` in the production `application.yml` and restart, so the `/get-app` QR codes resolve to the App Store (already in Part 2; easy to forget on release day itself).
- [ ] Watch App Store Connect's Analytics and Crashes for the first several days, the same way a new Android release would be watched.
- [ ] Every future web UI change reaches app users only through a new build, a version bump, and another review (Part 2's closing note) — unlike the web app, it can't just be deployed; plan changes to the shared UI accordingly once the iOS app is live alongside the Android one.

---

## Part 11: Working from Windows with a cloud build service

A Mac is not required to produce and ship the iPhone app. The Capacitor iOS project is plain configuration and source files until it is compiled, so everything up to compiling, signing and uploading can be done on the Windows development machine, and a cloud service with macOS build machines does the rest. Apple's tools (Xcode, the Simulator, Safari's Web Inspector) run only on macOS, so the cost is in testing and debugging, not in building.

### 1. What is done on Windows

- [ ] (done, 2026-12-04) `npx.cmd cap add ios` in `mobile`. Capacitor 8 generates a Swift Package Manager project (`mobile/ios/App/CapApp-SPM/Package.swift`), so neither CocoaPods nor a Mac is needed for this step. Commit `mobile/ios`; its own `.gitignore` already excludes the generated web files and build output.
- [ ] After a plugin is added or upgraded (any change to `mobile/package.json`, including one pulled from git), `npm.cmd install` in `mobile` first (as for Android). It must run in `mobile`, not the repository root. Commit the updated `mobile/package-lock.json` with it: Codemagic's `npm ci` installs exactly what the lock file lists.
- [ ] After every web UI or plugin change, `npm.cmd run sync` in `mobile` (as for Android). This updates `mobile/ios` as well as `mobile/android`; commit the result so the cloud build sees it.
- [ ] Check the sync output for "does not have a Package.swift" warnings. A plugin with that warning is silently left out of the iOS build. Upgrade it to a version with Swift Package Manager support (as with speech recognition, Part 1 "Voice search"), or replace it. Switching the whole project back to CocoaPods is possible but needs a Mac to run `pod install`, so avoid it.
- [ ] (done, 2026-12-04) Edit `mobile/ios/App/App/Info.plist` directly in a text editor: the usage strings and `ITSAppUsesNonExemptEncryption` from Part 2, "Build on the Mac". Location, microphone, speech recognition and the encryption flag are in. Add `NSCameraUsageDescription` only when QR scanning is built: App Review can question a permission the build never uses.
- [ ] (done, 2026-12-04) `npm.cmd run assets -- --ios` for the icons and splash screens.
- [ ] All Apple account work is in a browser: the Developer Program enrollment, the App ID `com.jukeanator.app` (Certificates, Identifiers & Profiles), the app record in App Store Connect, and an **App Store Connect API key** (Users and Access > Integrations > App Store Connect API, role App Manager so it can also create signing certificates). Download the `.p8` key once, keep it out of git, and note the Key ID and Issuer ID. Part 12 has these steps click by click.

### 2. Choosing a cloud build service

- **Codemagic (recommended).** Supports Capacitor projects directly, has a free monthly allowance of macOS build minutes, and with the App Store Connect API key it creates and renews the distribution certificate and provisioning profile itself ("automatic code signing"), so no certificate is ever handled on a Mac. It can upload each build straight to TestFlight. The build is described in a `codemagic.yaml` at the repository root (or set up in its web UI): install Node, `npm ci` and `npx cap sync ios` in `mobile`, set the build number, build the `.ipa` with Xcode, then publish to App Store Connect.
- **GitHub Actions macOS runners.** Workable and close to free for a private repository's monthly minutes, but signing is set up by hand: fastlane `match` or manually exported certificates stored as repository secrets. More work to set up and to keep running than Codemagic.
- **Ionic Appflow.** Ionic's own build service for Capacitor. Ionic has scaled back its commercial products, so confirm that Appflow is still offered to new customers before choosing it.
- **A rented cloud Mac (for example MacinCloud).** A remote macOS desktop with Xcode, paid by the hour or month. Not needed for routine builds, but useful for the occasional Xcode-only task: the Simulator (screenshots, Part 5), Safari's Web Inspector, or diagnosing a build failure the cloud log does not explain.

Whichever service is used, it must build with a current Xcode and iOS SDK, since Apple refuses uploads built with an old one (Part 2). The hosted services keep their machines current, which is an advantage over an older iMac that cannot run the newest macOS.

### 3. Testing and debugging without a Mac

- **No Simulator on Windows.** Every iOS test is a TestFlight build on a real iPhone (Part 3, step 7, "Set up TestFlight itself"; internal testers need no Apple review). Each test cycle is: sync and commit on Windows, cloud build and upload, wait for App Store Connect to process the build, install from the TestFlight app.
- **Most of the UI can still be tested in a desktop browser.** The app loads its screens from `https://www.jukeanator.com`, the same as the Web/Mobile UI, so layout, search, queueing and payments can be checked in Chrome or Edge on Windows (with the browser's device emulation) before any iOS build.
- **What only an iPhone can test:** the native plugins (voice search, and native geolocation once added), the permission prompts and their `Info.plist` texts, the WebView's behaviour with the payment methods (Part 1b, "Native payment sheets"), the notch and home-indicator safe areas, and the keyboard.
- **No WebView inspector on Windows.** Inspecting the page inside the app on an iPhone needs Safari on a Mac (Develop menu). Without one, iOS-only problems are found from what the page shows, server logs, and trial builds, which is slow. Keep a Mac (an iMac that can run a current macOS, or a rented cloud Mac) available for this, even if routine builds run in the cloud.

### 4. App Review is the same either way

The build route does not change App Review. Apple's guideline 4.2 risk (an app that is only a website in a wrapper) applies equally to a build from a Mac or from the cloud, and the app loads the live site, so Part 1b's native features are what carry the submission.

### 5. Codemagic setup

The build is defined in [codemagic.yaml](../codemagic.yaml) at the repository root (added 2026-12-04). It has two workflows: `ios-compile-check`, an unsigned simulator build that only checks that the project compiles (see below), and `ios-testflight`, which runs `npm ci` and the Capacitor sync in `mobile`, applies the signing profiles, sets the build number to one more than the newest TestFlight build, builds the signed `.ipa`, and uploads it to App Store Connect. Builds are started by hand from the Codemagic UI.

Before the first build:

- [ ] Apple side first (Part 12): the Developer Program enrollment, the App ID `com.jukeanator.app`, the app record in App Store Connect, and the App Store Connect API key (`.p8`, Key ID, Issuer ID).
- [ ] (done, 2026-12-04) Replace Capacitor's placeholder icon: `npm.cmd run assets -- --ios` in `mobile`, then commit `mobile/ios`. This generated the 1024x1024 App Store icon (no transparency, as Apple requires) and light and dark splash screens from `mobile/assets`. Capacitor's three placeholder `splash-2732x2732*.png` files were deleted, since the new catalog no longer references them. Rerun the command after changing any image in `mobile/assets`.
- [ ] (done, 2026-12-05) Commit and push `codemagic.yaml`, `mobile/ios`, and the `mobile/package.json` and `package-lock.json` changes. Codemagic builds only what is in GitHub.
- [ ] (done, 2026-12-05) Sign up at codemagic.io with **Sign up with GitHub**, using the GitHub account that owns the repository (`fctdm02`). When GitHub asks which repositories the Codemagic GitHub App may access, choose **Only select repositories** and pick `jukeanator-engine`.
- [ ] (done, 2026-12-05) In Codemagic, **Add application** > GitHub > select `jukeanator-engine`. If it asks for a project type, choose the Capacitor (Ionic Capacitor) option. On the application page, select **codemagic.yaml** as the configuration (instead of the Workflow Editor), so Codemagic reads the workflow from the file in the repository.
- [ ] (done, 2026-12-05) Billing: stay on the free plan, which needs no action. The Billing page (left menu) shows **Free macOS minutes personal use** with a counter out of 500 per month; do not click **Enable subscription**. Billing details stay N/A and Billing history says No previous transactions, meaning no card is on file and nothing is charged.
- [ ] (done, 2026-12-05: first run succeeded, log ends with `** BUILD SUCCEEDED **`, about 1 minute in total) Optional, possible before Apple approves the enrollment: run the **iOS compile check (unsigned)** workflow (`ios-compile-check` in `codemagic.yaml`, added 2026-12-05). The application > Start new build > branch `main` > workflow **iOS compile check (unsigned)**. It runs the same npm and Capacitor steps, resolves the Swift packages, and builds the app for the iOS Simulator with signing turned off, so it needs no Apple account, integration, certificate or profile. A green build means the project compiles; a failure shows the Xcode error in the build log and in the `xcodebuild-compile-check.log` artifact. The first run took about 1 minute of build time (the Xcode step 22 seconds). It does not produce an installable app.
- [ ] (done 2026-12-07) Codemagic left menu **Settings** (Personal Account) > General settings > **Integrations** > **Developer Portal** > **Connect**: App Store Connect API key name **JukeANator App Store Connect**, the Issuer ID and Key ID (copied from App Store Connect), and the `.p8` file from `C:\Users\jukeanator\keystores\`. Saved; the key shows with a green dot (Key: Y9RVVQX37S) and the row's button becomes **Manage keys**. The name must match `integrations.app_store_connect` in `codemagic.yaml`; change one or the other if a different name is used.
- [ ] (done 2026-12-07) Same Settings page, codemagic.yaml settings > **Code signing identities** > **iOS certificates** > **Generate certificate**: Reference name `JukeANator Apple Distribution`, Certificate type **Apple Distribution**, API key JukeANator App Store Connect > **Create certificate**. Codemagic created the certificate in the Apple account (Digital Jukebox Technologies, L.L.C. (Distribution), expires Dec 7, 2027) and stores it. It then offered the `.p12` file and its password **once**: the file is `C:\Users\jukeanator\keystores\jukeanator_apple_distribution.p12`, and the password is kept in a safe place, never in git or in these docs. Apple allows only a few distribution certificates, so reuse this one rather than generating more.
- [ ] (done 2026-12-07) The App Store profile had to be created at Apple first, since Fetch profiles finds only existing ones: developer.apple.com/account/resources/profiles/list > **Generate a profile** > Distribution, **App Store Connect** > Continue > App ID JukeANator (`6HGC365Y5V.com.jukeanator.app`) > Continue > the Digital Jukebox Technologies, L.L.C. (Distribution) certificate > Continue > Provisioning Profile Name `JukeANator App Store` > **Generate**. No need to download it.
- [ ] (done 2026-12-07) Back in Codemagic, Code signing identities > **iOS provisioning profiles** > **Fetch profiles**: under App Store profiles tick **JukeANator App Store (com.jukeanator.app)**, enter the reference name `jukeanator_app_store` (required, but not used by `codemagic.yaml`), and click **Download selected**. The profile is listed under Available provisioning profiles. The `ios_signing` section of `codemagic.yaml` picks it up by distribution type and bundle identifier.
- [ ] Next year: the distribution certificate and the profile expire on Dec 7, 2027. Generate a new certificate in Codemagic, regenerate the profile with it at Apple, and fetch it again.
- [ ] (done 2026-12-07) Put the app's numeric Apple ID (App Store Connect > the app > App Information > Apple ID) into `APP_STORE_APPLE_ID` in `codemagic.yaml`: **6844036861**. The build-number step needs it.
- [ ] (done 2026-12-07: first signed build finished green, 2 min 40 s, commit 5149fc1; Build the signed .ipa 32 s, Publishing 1 min 12 s) Start a build: the application > Start new build > branch `main` > workflow **iOS TestFlight**. The dialog defaults to the first workflow in the file, iOS compile check (unsigned), so change it; if iOS TestFlight is missing, click the refresh button next to the list. The build may sit with all steps grey for several minutes while it waits for a free macOS machine; that is a queue, not a failure. The unsigned compile check took under a minute (57 seconds on 2026-12-05); the signed build adds signing, packaging and the upload, so expect a few minutes, plus App Store Connect's processing time afterwards.
- [ ] (done 2026-12-07) When App Store Connect has processed the build, add internal testers in TestFlight (Part 3, step 7) and install it with the TestFlight app on an iPhone. Build 1 showed in App Store Connect > Apps > JukeANator > **TestFlight** tab as "Ready to Submit, expires in 90 days" within minutes, with no export-compliance question (Info.plist declares no non-exempt encryption). Internal group **JukeANator testers** created with the **+** next to INTERNAL TESTING, automatic distribution on (cannot be changed later), so every new Codemagic build reaches the group. Thomas Myers added as the internal tester; the invitation email went to `tom.myers@jukeanator.com`.
- [ ] (done 2026-12-07) First install, without an iPhone of our own: the invitation email was forwarded to a housemate, who installed TestFlight with their own Apple Account, tapped **View in TestFlight** on the iPhone, accepted, and opened the app. It started and appeared to work; no thorough testing yet. An invitation's link is single-use: once redeemed, it is tied to the Apple Account that redeemed it, so forwarding works for one person per invitation, not as a way to add more testers.
- [ ] Not a requirement: Apple sets no minimum number of testers or testing period before App Store submission (unlike Google Play's closed-test rule for new personal accounts). TestFlight testing is for our own confidence; App Review judges the submitted build itself.
- [ ] To add more testers who are not App Store Connect users: create an **External Testing** group, fill in Test Information, and add the build. The first build of a version needs Beta App Review (often about a day). Then invite by email, or turn on a **public link** that anyone can open in TestFlight (with an optional tester limit). Internal testers must be App Store Connect users of the team (up to 100).

Notes:

- **The version shown to users** (`MARKETING_VERSION`, 1.0.1 today) is not changed by the build. Change it in `mobile/ios/App/App.xcodeproj/project.pbxproj` (both `MARKETING_VERSION` lines) before starting a release with a new version number.
- **The server URL** baked into the bundled UI comes from `JUKEANATOR_API_BASE_URL` in `codemagic.yaml` (production). To build against a test server, change it there for that build.
- **If a build fails,** the build log in Codemagic shows the failing step, and the Xcode logs are kept as artifacts. Signing errors almost always mean the profile or certificate setup above is incomplete, not a problem in the project.
- **Free tier:** the free personal plan includes 500 macOS build minutes per month (shown on the Billing page as **Free macOS minutes personal use**, as of 2026-12-05), far more than occasional TestFlight builds need. No card is on file; do not click **Enable subscription**.
- **Build history:** the Builds page (left menu) lists every build with its workflow, branch, commit and duration. Build #1 (2026-12-05) was the compile check from commit 187967b. The first iOS TestFlight build (2026-12-07, commit 5149fc1, 2 min 40 s) became TestFlight build 1; the build-number step reads the newest TestFlight build, so the next upload becomes build 2.
- **TestFlight builds expire after 90 days.** Build 1 expires about 2027-03-07; start a new Codemagic build before then if testing continues.

---

## Part 12: Apple Developer enrollment and App Store Connect setup

The Apple account work that must be finished before the first Codemagic build (Part 11, section 5). All of it is done in a web browser on Windows, plus an iPhone for two-factor authentication. Apple changes these screens from time to time, so the menu names below may differ slightly; the order of the steps does not.

Enroll as the **organization** Digital Jukebox Technologies, L.L.C., the same entity as the Google Play account (see [google-appstore-submission-checklist.md](google-appstore-submission-checklist.md)), not as an individual. An organization enrollment shows the company as the seller on the App Store, and the app can later be transferred or given more team members. An individual enrollment shows a person's name and cannot be converted later without Apple Support.

### 1. Before enrolling

- [ ] (done 2026-12-05) **D-U-N-S number.** The company already has one (it was used for the Google Play organization account). Apple reads the company's legal name and address from the Dun & Bradstreet record, so they must match exactly what is typed into the enrollment form, including the "L.L.C." spelling. Check it with Apple's D-U-N-S lookup tool (developer.apple.com/enroll/duns-lookup). If Apple says the number is not found, submit the lookup form; Apple and D&B can take up to about 5 business days to add it to Apple's records.
- [ ] (done) **A public website on the company's domain**: `https://www.jukeanator.com`. Apple checks that it exists.
- [ ] (done 2026-12-05) **A work email on that domain** for the Apple Account: use `tom.myers@jukeanator.com`, as for Google Play, so both store accounts have the same owner address. Apple may reject or delay enrollments made with a free email address such as Gmail or Yahoo.
- [ ] (done 2026-12-05) **An Apple Account (Apple ID) with two-factor authentication.** If `tom.myers@jukeanator.com` is not already an Apple Account, create one at account.apple.com (Create Your Apple Account), using the legal first and last name of the person enrolling, and verify the email and a phone number. Two-factor authentication is turned on during creation; the codes go to the iPhone or to the trusted phone number. Keep this Apple Account separate from the personal one used for music and iCloud.
- [ ] (done 2026-12-05) **Legal authority.** The person enrolling must be able to bind the company to legal agreements (an owner or officer). Apple may phone to confirm this.

### 2. Enroll

The quickest route is the **Apple Developer app** on an iPhone (free in the App Store). It accepts organization enrollments in the United States and charges the fee through the iPhone's Apple payment method. The web route below collects the same information.

- [ ] (done 2026-12-05) Enrollment submitted on the web, signed in as `tom.myers@jukeanator.com`. **Enrollment ID: P7M7327R67** (quote it in any contact with Apple Developer Support). Note: the free developer profile page (developer.apple.com/account) is not the enrollment; the entity type choice appears only after developer.apple.com/programs/enroll, Start Your Enrollment, and the personal details page.
  - Personal details: the enrolling person's legal name as on the government ID, phone and home address.
  - Entity type: **Company / Organization**.
  - Organization: Apple filled in the legal entity name **Digital Jukebox Technologies, L.L.C.**, the address (325 E 7th St, Royal Oak, MI 48067-2711) and the D-U-N-S number from the D&B record. The IRS EIN letter prints the name without punctuation ("Digital Jukebox Technologies L L C"); that is the same name, and Apple checks against D&B.
  - Website `https://www.jukeanator.com`, organization phone +1 (313) 319-8105, signing authority "owner/founder", work email `tom.myers@jukeanator.com` verified with a one-time code.
- [ ] (done 2026-12-06) Apple verifies the organization. This usually takes a few business days, and can take up to about two weeks. Here it took one day: Apple's email "Continue your Apple Developer Program enrollment." (to `tom.myers@jukeanator.com`, 2026-12-06) said the enrollment request had been accepted.
- [ ] (no longer needed) **Answer Apple's verification call.** Apple often phones the enrolling person to confirm the company details and their authority. The call may come from an unknown or international number. If it is missed, the enrollment stalls until Apple tries again or is contacted through developer.apple.com/contact. The request was accepted on 2026-12-06, so this step is past.
- [ ] (done 2026-12-07) After the acceptance email, sign in at developer.apple.com/account, accept the **Apple Developer Program License Agreement** (only the Account Holder can), and **purchase the membership**: 99 USD per year, renewed automatically. Paid by the owner on 2026-12-07. Apple said the purchase may take up to 48 hours to process.
- [ ] (done 2026-12-07) The membership is active when the "Welcome to the Apple Developer Program" email arrives, or as soon as App Store Connect opens for the organization. Here it was active the same day as the payment: after signing out and back in, appstoreconnect.apple.com showed the account as Digital Jukebox Technologies, L.L.C. with an empty Apps list. If the membership ever seems stuck, check developer.apple.com/account for the membership status, then contact Apple Developer Support (developer.apple.com/contact) with the enrollment ID.
- [ ] (done 2026-12-07) Note the **Team ID** (10 characters) from developer.apple.com/account: sign in, then scroll down the Account page to the **Membership details** card (the address bar shows `#MembershipDetailsCard`). It is not in App Store Connect. **Team ID: 6HGC365Y5V.** The same card shows the entity name, Enrolled as Organization, the Account Holder, and the renewal date (December 7, 2027, auto-renew on). The Team ID is also shown at the top right of Certificates, Identifiers & Profiles. Part 4 (Universal Links) needs it: the `appIDs` entry is `6HGC365Y5V.com.jukeanator.app`.

### 3. App Store Connect agreements

- [ ] (done 2026-12-07) Sign in at appstoreconnect.apple.com with the same Apple Account. If a banner asks to review an agreement, the Account Holder must accept it; nothing can be uploaded while an agreement is outstanding. On the first sign-in the Apps page showed banners for EU trader status, the holiday review schedule (reviews slower from December 18 to 25, 2026), new age-rating questions, and two China mainland requirements (AIGC services declaration and security assessment). The China items do not apply while the app is not distributed in China mainland (Part 9, section 3); the age-rating questions are answered with the age rating (Part 7).
- [ ] (done 2026-12-07) **Trader status** (EU Digital Services Act), required by the banner on the Apps page. Declared **Trader**, as on Google Play (Part 8, section 2). Only an Admin or the Account Holder can set it. How:
  - App Store Connect, top menu, the **•••** button right of Trends > **Business**. The Business page lists the company, the agreements, and a red DSA box.
  - In the red box, **Complete Compliance Requirements** > choose **I'm a trader under the DSA** > Next.
  - Contact Information Verification: the address comes from the D&B record and cannot be edited here (325 E 7th St, Royal Oak, Michigan 48067-2711). Entered: country calling code United States (+1), phone `3133198105`, email `support@jukeanator.com`.
  - Confirm Contact Information shows what is published in the EU: the company name, address, +1 (313) 319-8105, support@jukeanator.com and D-U-N-S number 080181666. Confirm.
  - Apple's email "Your trader contact information was verified." arrived within a minute, and the Business page then showed a Compliance section: Digital Services Act, 27 countries or regions, Active.
- [ ] (checked 2026-12-07) Agreements on the Business page: **Free Apps Agreement Active** (Dec 7, 2026 to Dec 6, 2027). The **Paid Apps Agreement** shows New with "View and Agree to Terms" and a "Sign the Paid Apps Agreement" banner; leave it unsigned (Part 8, section 1).
- [ ] Business (Agreements, Tax, and Banking): the **Free Apps** agreement should show as Active. Leave the Paid Apps agreement, banking and tax forms unset (Part 8).
- [ ] Add a second Admin under Users and Access if another trusted person exists (Part 8, section 4).

### 4. Register the App ID

Done 2026-12-07: the Identifiers list shows **JukeANator, com.jukeanator.app**.

- [ ] (done) developer.apple.com/account/resources/identifiers/list (**Certificates, Identifiers & Profiles** > **Identifiers**). With no App IDs yet, the page shows a **Register an App ID** button; later, use the **+** next to Identifiers.
- [ ] (done) Select **App IDs** (selected by default) > Continue > type **App** > Continue.
- [ ] (done) Description: `JukeANator`. Bundle ID: **Explicit** (selected by default), `com.jukeanator.app`. The App ID Prefix is the Team ID, 6HGC365Y5V. This must match `appId` in `mobile/capacitor.config.json` and can never be changed once a build is uploaded.
- [ ] (done) Capabilities: none checked. Push Notifications and Associated Domains are turned on later, when those features are built (Part 4), by editing this App ID.
- [ ] (done) Continue > the **Confirm your App ID** summary > **Register**.

### 5. Create the app record in App Store Connect

Done 2026-12-07: the app record JukeANator exists, **Apple ID 6844036861**.

- [ ] (done) appstoreconnect.apple.com/apps > **Add Apps** (or the **+** next to Apps) > **New App**.
- [ ] (done) Platforms: **iOS**. **Company Name: JukeANator.** This field appears only when creating the first app and cannot be changed later; it is the developer name shown under the app on the App Store, chosen to match the Google Play developer name (the seller is still shown as Digital Jukebox Technologies, L.L.C.). Name: **JukeANator** (shown on the App Store, 30 characters at most, and unique across the whole store; it was accepted). Primary language: **English (U.S.)**. Bundle ID: **JukeANator - com.jukeanator.app** from the list (it appears once section 4 is done). SKU: `jukeanator-ios`, an internal reference that customers never see. User Access: **Full Access**.
- [ ] (done) Click **Create**. The dialog closed and the Apps page still said "No Apps" until the page was reloaded (F5); after that JukeANator was listed with "iOS 1.0 Prepare for Submission". If this happens again, reload before creating the app a second time.
- [ ] (done) Open the new app > **App Information** (under General) and copy the numeric **Apple ID**: **6844036861** (it is also in the page address, `appstoreconnect.apple.com/apps/6844036861/...`). It is in `APP_STORE_APPLE_ID` in `codemagic.yaml`. It is an identifier, not a secret.
- [ ] The rest of the listing (description, screenshots, privacy answers, age rating) is filled in later, before submission (Parts 5 to 9). A TestFlight build does not need it, except that external testing needs the TestFlight test information (Part 3, step 7).

### 6. Create the App Store Connect API key for Codemagic

The key lets Codemagic create the signing certificate, fetch the provisioning profile, read the latest build number, and upload builds, without anyone's Apple password or two-factor codes.

Done 2026-12-07: Team Key **Codemagic**, App Manager access, **Key ID Y9RVVQX37S**, **Issuer ID 879bb04c-fa15-46a7-bc61-4f4d2c1f7d47**. The key file is `C:\Users\jukeanator\keystores\AuthKey_Y9RVVQX37S.p8`. The Key ID and Issuer ID are identifiers, not secrets; the `.p8` file is the secret. When entering the IDs in Codemagic, copy them from the App Store Connect page rather than retyping them.

- [ ] (done) If the Users and Access link cannot be found, open `appstoreconnect.apple.com/access/integrations/api` directly. It is **Users and Access** > **Integrations** tab > **App Store Connect API** > **Team Keys**.
- [ ] (done) The first time, the Account Holder must click **Request Access** and accept the terms. Access was approved immediately ("Your request to access the App Store Connect API was approved.").
- [ ] (done) Click **Generate API Key** (or the **+** button). Name: `Codemagic`. Access: **App Manager**. Click **Generate**. If Codemagic later reports that it is not allowed to create certificates or profiles, revoke this key and generate a new one with **Admin** access.
- [ ] (done) Note the **Issuer ID** (shown above the list of keys, with a Copy link) and the new key's **Key ID** (in the key's row).
- [ ] (done) Click **Download** next to the key. Apple allows this **only once**. The file `AuthKey_<Key ID>.p8` lands in Downloads; it was moved to `C:\Users\jukeanator\keystores\`, next to the Android upload keystore. Never commit it. If it is lost or exposed, revoke it on the same page and generate a new one.
- [ ] Keep a backup copy of the `.p8` file in a safe place outside this PC (as for the Android upload keystore).

Then continue with the Codemagic steps in Part 11, section 5.
