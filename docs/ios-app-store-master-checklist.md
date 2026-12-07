# Master Checklist: iOS App from a Windows PC to the Apple App Store

A start-to-finish procedure for turning a web UI into an iPhone app with Capacitor and publishing it on the App Store, without owning a Mac. Apple's build tools run only on macOS, so the cloud service Codemagic builds, signs and uploads the app. Everything else is done on Windows and in a web browser.

This is the route taken for JukeANator in December 2026. The JukeANator values are given as examples so that the procedure can be repeated for another app, or for this one on a new PC. The detailed, JukeANator-specific record (with the App Review arguments) is [apple-appstore-submission-checklist.md](apple-appstore-submission-checklist.md); the Android equivalent of this document is [android-google-play-master-checklist.md](android-google-play-master-checklist.md).

Status markers: (done) means done for JukeANator; (not yet) means not done for JukeANator yet, so the steps are from Apple's documentation rather than from experience. Apple changes its web pages from time to time; the order of the steps matters more than the exact menu names.

---

## Reference values (JukeANator)

- Legal entity: Digital Jukebox Technologies, L.L.C. (organization), D-U-N-S 080181666, 325 E 7th St, Royal Oak, MI 48067-2711.
- Owner Apple Account: `tom.myers@jukeanator.com`, with two-factor authentication. Public support email: `support@jukeanator.com`. Public phone: +1 313-319-8105.
- App ID (bundle ID): `com.jukeanator.app`. The same value is the Android application ID. Permanent once a build is uploaded.
- Apple Developer enrollment ID: P7M7327R67. Team ID: 6HGC365Y5V. Membership renews 2027-12-07.
- App Store Connect app: name JukeANator, Company Name JukeANator, SKU `jukeanator-ios`, Apple ID 6844036861.
- App Store Connect API key: name Codemagic, App Manager access, Key ID Y9RVVQX37S, Issuer ID 879bb04c-fa15-46a7-bc61-4f4d2c1f7d47.
- Codemagic: signed in with GitHub account `fctdm02`, application `jukeanator-engine`, integration name `JukeANator App Store Connect`.
- Signing: Apple Distribution certificate (Codemagic reference JukeANator Apple Distribution, expires 2027-12-07); provisioning profile `JukeANator App Store` (Codemagic reference `jukeanator_app_store`).
- TestFlight: internal group `JukeANator testers`, automatic distribution on.

Secret files, all in `C:\Users\jukeanator\keystores\` and never in git (keep a backup of each off the PC):

- `AuthKey_Y9RVVQX37S.p8`: the App Store Connect API key. Apple allows only one download.
- `jukeanator_apple_distribution.p12`: the distribution certificate. Its password is kept in a password manager, not in any document.

---

## Phase 1: Decisions to make first

- [ ] (done) Enroll as an **organization**, not an individual. The App Store then shows the company as the seller, and team members can be added. An individual enrollment cannot be converted later without Apple Support.
- [ ] (done) An organization needs a **D-U-N-S number** from Dun and Bradstreet. Apple reads the legal name and address from that record, so they must match exactly (including spelling such as "L.L.C.").
- [ ] (done) A **public website** on the company's domain, and a **work email address** on that domain for the owner's Apple Account. Apple may delay enrollments made with a free email address (Gmail, Yahoo).
- [ ] (done) The **app identifier** (reverse domain, for example `com.jukeanator.app`). Use the same one for iOS and Android. It can never change once uploaded.
- [ ] (done) Whether the app sells anything. A free app with no In-App Purchase needs no banking or tax forms at Apple. JukeANator sells song credits for a physical service through Braintree, which Apple's guideline 3.1.3(e) allows outside In-App Purchase.
- [ ] (done) The build route: Codemagic, because it supports Capacitor and creates the signing certificate and profile through the API key. Alternatives are listed in the detailed checklist, Part 11, section 2.
- [ ] (done) Costs: Apple Developer Program 99 USD per year. Codemagic free personal plan: 500 macOS build minutes per month, no card needed.

## Phase 2: Windows tools

- [ ] (done) Node.js LTS, version 22 or newer: `winget install OpenJS.NodeJS.LTS`, then open a new PowerShell window and check `node --version`.
- [ ] (done) If PowerShell says "npm.ps1 cannot be loaded because running scripts is disabled", type `npm.cmd` and `npx.cmd` instead of `npm` and `npx` (used throughout below), or allow local scripts once with `Set-ExecutionPolicy -Scope CurrentUser RemoteSigned`.
- [ ] (done) Git, and the repository on GitHub. Codemagic builds only what is pushed to GitHub.
- [ ] No Mac, Xcode or CocoaPods is needed. A Mac is useful only for the iOS Simulator and for inspecting the app's WebView with Safari.

## Phase 3: The Capacitor project

The web UI stays in one place (`src/main/resources/static/app`); the `mobile` folder holds only the wrapper. How the wrapper works is in [MobileApp.md](MobileApp.md).

- [ ] (done) `mobile/capacitor.config.json` with `appId` (the app identifier) and `appName`.
- [ ] (done) A script that copies the web UI into `mobile/www` and sets the server URL (`mobile/scripts/sync-web.mjs`, run by `npm.cmd run sync-web`). The server must allow the app origins in CORS: `capacitor://localhost` for iOS and `https://localhost` for Android.
- [ ] (done) Install Capacitor and create the iOS project, from the `mobile` folder:

```
npm.cmd install @capacitor/core @capacitor/android @capacitor/ios
npm.cmd install -D @capacitor/cli
npm.cmd run sync-web
npx.cmd cap add ios
```

- [ ] (done) Capacitor 8 creates `mobile/ios` as a **Swift Package Manager** project (no Podfile), so it works without a Mac. Commit `mobile/ios` to git.
- [ ] (done) **Check every plugin for Swift Package Manager support.** If `cap sync` prints "does not have a Package.swift" for a plugin, that plugin is silently left out of the iOS build. Upgrade or replace it. (JukeANator: `@capacitor-community/speech-recognition` 7.0.1 had this problem; 8.0.0 fixed it.)
- [ ] (done) **Permission texts** in `mobile/ios/App/App/Info.plist`, edited in a text editor (`cap sync` does not overwrite them). Every permission the app uses needs a plain-language reason, or iOS closes the app when the permission is first requested. JukeANator has `NSLocationWhenInUseUsageDescription`, `NSMicrophoneUsageDescription` and `NSSpeechRecognitionUsageDescription`. Do not add a text for a feature that is not in the build (App Review can question it).
- [ ] (done) **Export compliance flag** in `Info.plist`: `ITSAppUsesNonExemptEncryption` set to `false` when the app uses only standard HTTPS. App Store Connect then stops asking the encryption question on every upload.
- [ ] (done) **App icon and splash screens**: put the source images in `mobile/assets` (`icon-only.png` at 1024 x 1024, `splash.png`, `splash-dark.png`), then run `npm.cmd run assets -- --ios`. The App Store icon must have no transparency and no rounded corners. Delete any placeholder images the new asset catalog no longer uses.
- [ ] (done) The version shown to users is `MARKETING_VERSION` in `mobile/ios/App/App.xcodeproj/project.pbxproj` (two lines, Debug and Release). The build number is set by Codemagic.
- [ ] After a plugin is added or upgraded (any change to `mobile/package.json`, including one pulled from git): `npm.cmd install` in `mobile`, before the sync below. It must run in `mobile`; in the repository root it fails with "Could not read package.json" (ENOENT). Commit the updated `mobile/package-lock.json` too: Codemagic runs `npm ci`, which installs exactly what the lock file lists.
- [ ] After every web UI or plugin change: `npm.cmd run sync` in `mobile` (updates both `mobile/ios` and `mobile/android`), then commit and push.

## Phase 4: Apple Developer Program enrollment

Allow from one day to about two weeks for Apple's verification. JukeANator: submitted 2026-12-05, accepted 2026-12-06, active 2026-12-07.

- [ ] (done) Check that Apple finds the company: developer.apple.com/enroll/duns-lookup. If it is not found, submit the lookup form and allow up to about 5 business days.
- [ ] (done) Create the owner's **Apple Account** at account.apple.com with the work email, the legal name of the person enrolling, and two-factor authentication. Keep it separate from any personal Apple Account.
- [ ] (done) Enroll at developer.apple.com/programs/enroll, Start Your Enrollment (or in the Apple Developer app on an iPhone). Entity type **Company / Organization**. Apple fills in the legal name, address and D-U-N-S number from Dun and Bradstreet. Enter the website, the organization phone, the signing authority (for example owner/founder), and verify the work email with a one-time code. Note the **enrollment ID** for any contact with Apple.
- [ ] (done) Wait for Apple's email that the enrollment was accepted. Apple may phone to confirm the details; answer unknown numbers during this time.
- [ ] (done) Sign in at developer.apple.com/account, accept the **Apple Developer Program License Agreement**, and pay the membership fee. Only the Account Holder can do this.
- [ ] (done) Apple says processing can take up to 48 hours. The membership is active once App Store Connect (appstoreconnect.apple.com) opens for the organization; sign out and back in to check.
- [ ] (done) Note the **Team ID**: developer.apple.com/account, scroll down to the **Membership details** card. It is also shown at the top right of Certificates, Identifiers & Profiles. It is not in App Store Connect.

## Phase 5: App Store Connect setup

- [ ] (done) Sign in to App Store Connect and read the banners on the Apps page. Nothing can be uploaded while an agreement is waiting to be accepted.
- [ ] (done) **Free Apps Agreement**: check that it is Active. To find the Business page, click the **•••** button to the right of Trends in the grey top bar, then **Business**. Leave the Paid Apps Agreement, banking and tax unsigned unless the app charges through Apple.
- [ ] (done) **EU trader status** (Digital Services Act): on the Business page, **Complete Compliance Requirements**, choose **I'm a trader under the DSA**, enter the phone and email to publish (the address comes from Dun and Bradstreet and cannot be edited), and confirm. Apple verifies it by email, usually within minutes. A company that sells anything is a trader.
- [ ] (done) **Register the App ID**: developer.apple.com/account/resources/identifiers/list, **Register an App ID** (or the **+**), App IDs, App, Continue. Description (for example `JukeANator`), Bundle ID **Explicit** with the app identifier. Leave capabilities unchecked until a feature needs one (Push Notifications, Associated Domains). Continue, Register.
- [ ] (done) **Create the app record**: App Store Connect, Apps, **+**, New App. Platform iOS, Name (30 characters, unique across the store), Primary Language, Bundle ID from the list, SKU (an internal reference, for example `jukeanator-ios`), User Access Full Access. The **Company Name** field appears only for the first app and can never be changed; it is the developer name shown on the App Store. Click Create. If the list still says "No Apps", reload the page (F5) before creating it again.
- [ ] (done) Note the app's numeric **Apple ID**: open the app, General, **App Information**. It is also in the page address (`appstoreconnect.apple.com/apps/<Apple ID>/...`). It goes in `codemagic.yaml`.

## Phase 6: App Store Connect API key

The key lets Codemagic create the certificate and profile, read build numbers and upload builds, without an Apple password or two-factor codes.

- [ ] (done) Open `appstoreconnect.apple.com/access/integrations/api` (Users and Access, Integrations tab, App Store Connect API, **Team Keys**). The direct address is easier than finding the menu.
- [ ] (done) The first time, the Account Holder clicks **Request Access** and accepts the terms. Approval was immediate.
- [ ] (done) **Generate API Key**: Name `Codemagic`, Access **App Manager**, Generate. (If Codemagic later reports it cannot create certificates or profiles, revoke the key and create one with Admin access.)
- [ ] (done) Note the **Issuer ID** (above the list, with a Copy link) and the **Key ID** (in the key's row). They are identifiers, not secrets.
- [ ] (done) Click **Download** once. The file `AuthKey_<Key ID>.p8` lands in Downloads; move it to the keystores folder outside the repository and back it up. Apple never offers it again. If it is lost or exposed, revoke it and generate a new one.

## Phase 7: Codemagic account and application

- [ ] (done) Sign up at codemagic.io with **Sign up with GitHub**, using the GitHub account that owns the repository. When GitHub asks which repositories the Codemagic GitHub App may access, choose **Only select repositories** and pick the app's repository.
- [ ] (done) **Add application**, GitHub, select the repository. If asked for a project type, choose Capacitor (Ionic Capacitor). Select **codemagic.yaml** as the configuration (not the Workflow Editor).
- [ ] (done) Billing: stay on the free plan. The Billing page shows the free macOS minutes; do not click Enable subscription.
- [ ] (done) Add [codemagic.yaml](../codemagic.yaml) at the repository root. JukeANator's has two workflows:
  - `ios-compile-check`: an unsigned build for the iOS Simulator (`CODE_SIGNING_ALLOWED=NO`). It needs no Apple account, so it can run while the enrollment is pending, and proves the project compiles.
  - `ios-testflight`: `npm ci` and `npx cap sync ios` in `mobile`, `xcode-project use-profiles`, the build number set to one more than the newest TestFlight build (by `sed` on `project.pbxproj`, because the Capacitor project is not set up for `agvtool`), `xcode-project build-ipa`, and upload to App Store Connect with `submit_to_testflight: false`.
- [ ] (done) Commit and push `codemagic.yaml`, `mobile/ios` and the `mobile/package.json` changes. Optionally run the compile check first: application, **Start new build**, branch `main`, workflow iOS compile check (unsigned). JukeANator's first run succeeded in about one minute.

The signing parts of the `ios-testflight` workflow that must match the setup below:

```
    integrations:
      app_store_connect: JukeANator App Store Connect
    environment:
      ios_signing:
        distribution_type: app_store
        bundle_identifier: com.jukeanator.app
      vars:
        APP_STORE_APPLE_ID: 6844036861
```

## Phase 8: Codemagic signing setup

All on Codemagic's **Settings** page (left menu) for the Personal Account.

- [ ] (done) **Integrations** (under General settings), **Developer Portal**, **Connect**. API key name: exactly the name in `codemagic.yaml` (`JukeANator App Store Connect`). Paste the Issuer ID and Key ID (copy them from App Store Connect rather than retyping), choose the `.p8` file, Save. The key then shows with a green dot.
- [ ] (done) **Code signing identities** (under codemagic.yaml settings), **iOS certificates**, **Generate certificate**: a reference name (for example `JukeANator Apple Distribution`), Certificate type **Apple Distribution**, the API key above, **Create certificate**. Codemagic creates the certificate in the Apple account. It then shows the `.p12` file and its password **once**: download the file to the keystores folder and store the password in a password manager. Apple allows only a few distribution certificates, so reuse this one. Delete any extra copies left in Downloads.
- [ ] (done) **Create the App Store provisioning profile at Apple** (Codemagic's Fetch finds only existing profiles): developer.apple.com/account/resources/profiles/list, **Generate a profile**, Distribution, **App Store Connect** (not tvOS or Mac), Continue, the App ID, Continue, the Distribution certificate just created, Continue, Provisioning Profile Name (for example `JukeANator App Store`), **Generate**. No need to download it.
- [ ] (done) Back in Codemagic, Code signing identities, **iOS provisioning profiles**, **Fetch profiles**. Under App Store profiles tick the new profile, enter a reference name (for example `jukeanator_app_store`; required but not used by `codemagic.yaml`, which selects by distribution type and bundle ID), **Download selected**. It is then listed under Available provisioning profiles.

## Phase 9: The first signed build

- [ ] (done) Put the app's Apple ID into `APP_STORE_APPLE_ID` in `codemagic.yaml`, then commit and push.
- [ ] (done) Codemagic, Applications, the app's **Start new build**. Branch `main`. **Change the workflow**: the dialog defaults to the first workflow in the file (the compile check). If the wanted workflow is missing, click the refresh button next to the list. Leave the machine type at its default and both checkboxes unticked. Start.
- [ ] (done) The build may wait several minutes with all steps grey while a free macOS machine is assigned. That is a queue, not a failure.
- [ ] (done) A green build shows every step with a time. JukeANator's first signed build took 2 minutes 40 seconds, of which the upload ("Publishing") took 1 minute 12 seconds. If a step turns red, open it for the log; signing errors almost always mean the setup in Phase 8 is incomplete.

## Phase 10: TestFlight

- [ ] (done) App Store Connect, Apps, the app, **TestFlight** tab (next to Distribution and Analytics). The build appears under its version after processing, usually within minutes; Apple also emails. Status "Ready to Submit" means processing is complete. With `ITSAppUsesNonExemptEncryption` set, there is no export-compliance question.
- [ ] (done) **Internal group**: the blue **+** next to INTERNAL TESTING in the left column. Group name (for example `JukeANator testers`). Leave **Enable automatic distribution** ticked, so every new build reaches the group; this cannot be changed later. Create.
- [ ] (done) In the group, **+** next to Testers, tick the people, Add. Internal testers must be users of the App Store Connect team (up to 100). Each receives an invitation email.
- [ ] (done) **Install on an iPhone**: install the free **TestFlight** app from the App Store, open the invitation email on the iPhone itself, tap **View in TestFlight**, Accept, Install. Tapping the link on a PC only opens a web page.
- [ ] (done) Without an iPhone of one's own: forward the invitation to someone with an iPhone, who installs TestFlight with their own Apple Account and taps the link on their phone. Never sign them out of their Apple Account. Each invitation link works once and is then tied to the Apple Account that redeemed it.
- [ ] **External testers** (anyone not on the team): TestFlight, **+** next to External Testing, create a group, fill in **Test Information**, add the build. The first build of a version needs Beta App Review (often about a day). Then invite by email or turn on a **public link** (with an optional tester limit).
- [ ] TestFlight builds expire after 90 days. Upload a new build before then if testing continues.
- [ ] Apple requires **no minimum number of testers and no testing period** before submission. Testing is for one's own confidence.

## Phase 11: Testing on a real iPhone

Windows has no iOS Simulator, so every native test needs a TestFlight build on an iPhone. Check the shared UI first in a desktop browser; use the iPhone for what only it can show.

- [ ] (not yet) Sign up, verify email, sign in and out, change password, delete the account (Apple requires in-app account deletion, guideline 5.1.1(v)).
- [ ] (not yet) Every permission prompt shows the `Info.plist` text; allowing and refusing both behave sensibly.
- [ ] (not yet) Native plugins (for JukeANator: voice search, short and long phrases, tapping the microphone again to stop).
- [ ] (not yet) Location features (for JukeANator: the geo-fence works at the venue and refuses away from it).
- [ ] (not yet) Each payment method that will be offered, inside the app's WebView (card entry first). Hide methods that do not work.
- [ ] (not yet) Safe areas around the notch and home indicator, rotation, small and large iPhones, poor network.

## Phase 12: Listing, privacy and compliance (not yet done for JukeANator)

Details and JukeANator-specific answers are in the detailed checklist, Parts 5 to 9.

- [ ] Screenshots at the required sizes (Apple lists them in App Store Connect; in November 2026 the 6.9-inch display was the minimum). Without a Mac: take them on a real iPhone of a required size, or rent a cloud Mac and use the Simulator.
- [ ] App Review video if the app needs explaining (JukeANator: a song bought in the app playing on the jukebox), attached or linked without a sign-in.
- [ ] Privacy policy URL, and the **App Privacy** questionnaire (the app, App Privacy). The answers must match the privacy policy.
- [ ] **Age rating** questionnaire (App Information).
- [ ] Name, subtitle (30 characters each), keywords (100 characters), description, promotional text, category, copyright, support URL.
- [ ] **Price and availability**: Free; consider limiting countries to where the app is useful.
- [ ] **App Review Information**: sign-in required with a demo account entered in the provided fields, a contact phone that is answered, and notes explaining anything unusual (JukeANator: why credits are paid through Braintree, guideline 3.1.3(e)).
- [ ] Add a second Admin under Users and Access, so the account does not depend on one person.

## Phase 13: Submission and release (not yet done for JukeANator)

- [ ] Production server ready for the version being submitted.
- [ ] App Store tab, the version (for example 1.0), **Build**: select the TestFlight build already tested. There is no separate production upload; the same binary is submitted.
- [ ] Release option: **Manual release** for the first version, so it goes live only when everything that points to it is ready.
- [ ] **Add for Review** / Submit for Review. Review usually takes about a day; it is slower around holidays (Apple announced slower reviews from December 18 to 25, 2026).
- [ ] If rejected, reply in App Review's messages (Resolution Center). A metadata fix needs no new build; a code fix needs a new build and version.
- [ ] After approval: Release This Version (if manual), then put the App Store URL where users will find it (JukeANator: `mobile-app.ios-store-url` in the production `application.yml`, then restart).

## Every later release

- [ ] Change the web UI or plugins. If `mobile/package.json` changed, run `npm.cmd install` in `mobile` first. Then `npm.cmd run sync` in `mobile`, and check for "does not have a Package.swift" warnings.
- [ ] For a new user-visible version, change both `MARKETING_VERSION` lines in `project.pbxproj`. The build number increments automatically.
- [ ] Add an `Info.plist` usage text for any new permission, and revisit App Privacy for any new data collected.
- [ ] Commit and push, then start the iOS TestFlight workflow in Codemagic (change the workflow in the dialog).
- [ ] The build reaches the internal group automatically. Test it, then select it for the new version and submit, with "What's New" text.
- [ ] Web UI changes reach app users only through a new build and review, because the UI is bundled in the app.

## Yearly and occasional maintenance

- [ ] Apple Developer Program renewal (99 USD, auto-renew): JukeANator renews 2027-12-07.
- [ ] Distribution certificate and provisioning profile expire after a year (JukeANator: 2027-12-07). Generate a new certificate in Codemagic, regenerate the profile at Apple with it, and fetch it into Codemagic again.
- [ ] Free Apps Agreement period (JukeANator: Dec 7, 2026 to Dec 6, 2027). Accept renewed or updated agreements promptly; uploads are blocked while one is outstanding.
- [ ] Apple refuses uploads built with an old Xcode. Codemagic's `xcode: latest` keeps this current.
- [ ] Keep backups of the `.p8` key and the `.p12` certificate with its password.

## Lessons learned

- Take a screenshot of the actual page before following instructions from memory; Apple's menus differ from older guides. Two examples: the Team ID is only on developer.apple.com (Membership details), and the Business page is behind the **•••** button in App Store Connect.
- A new app may not appear in the Apps list until the page is reloaded.
- The `.p8` key and the `.p12` certificate can each be downloaded only once. Move them out of Downloads into the keystores folder immediately.
- Codemagic's Fetch profiles finds nothing until the profile has been created at Apple.
- The start-build dialog defaults to the first workflow in `codemagic.yaml`.
- Builds may queue for several minutes on the free plan.
- One forwarded TestFlight invitation is enough to test on someone else's iPhone; use an external group with a public link for more people.
- A new or upgraded plugin in `mobile/package.json` needs `npm.cmd install` in `mobile` before the sync, and every npm command here runs in `mobile`, not the repository root. Use `npm.cmd run sync`, not `cap sync` alone, which skips copying the web UI. Commit `mobile/package-lock.json` with the plugin change, or Codemagic's `npm ci` fails or installs the old version.
