# Read Me First

The following was discovered as part of building this project:

* The original package name 'com.djt.jukeanator-engine' is invalid and this project uses 'com.djt.jukeanator_engine' instead.

# Documentation

This file is for developers: building the application with Maven, running it from the source tree, and running the tests. Installing and configuring a jukebox PC is covered in separate guides:

- [WindowsConfig.md](WindowsConfig.md): Windows prerequisites (Java, media player), launch script, touchscreen, kiosk settings and auto-start.
- [LinuxConfig.md](LinuxConfig.md): the same for Linux Mint.
- [MasterConfig.md](MasterConfig.md): the MySQL database and master mode setup.
- [docs/MobileApp.md](docs/MobileApp.md): how the iOS/Android app wraps the Web/Mobile UI (see also "Mobile App Packaging/Deployment" below).
- [docs/ios-app-store-master-checklist.md](docs/ios-app-store-master-checklist.md) and [docs/android-google-play-master-checklist.md](docs/android-google-play-master-checklist.md): reusable step-by-step procedures for building a Capacitor app on Windows and publishing it on the App Store (with Codemagic) and Google Play.

# Setting Up a Development PC

Configure git once per PC so that `git pull` rebases local commits onto the remote branch, and sets uncommitted changes aside and restores them afterwards instead of refusing to pull:

```
git config --global pull.rebase true
git config --global rebase.autoStash true
```

Without `rebase.autoStash`, a rebasing `git pull` fails with "cannot pull with rebase: You have unstaged changes" whenever the working tree has any uncommitted edits, even ones unrelated to the incoming commits. If the restored changes conflict with the pulled commits, git reports it and keeps them in the stash list (`git stash list`) until the conflict is resolved.

# Building the Application

Build the WAR from the project directory with the Maven wrapper (no separate Maven install is needed). On Linux:

```
./mvnw clean package -DskipTests
```

On Windows:

```
mvn clean package -DskipTests
```

In PowerShell, use `.\mvnw.cmd` instead of `mvnw.cmd`.

This creates `target/jukeanator-engine-0.0.1-SNAPSHOT.war`. `-DskipTests` skips the tests, some of which need a local MySQL server (see "Live Integration Tests"). To deploy the WAR on a jukebox PC, see [WindowsConfig.md](WindowsConfig.md) or [LinuxConfig.md](LinuxConfig.md).

# Deploying to the Production Server

The `prod` Maven profile builds the WAR, runs the tests, and deploys it to the production master instance in one step (Windows, from the project directory):

```
mvnw clean deploy -Pprod
```

To deploy without the tests (for example, a change to the static web pages only; see also "Website-only changes" below), add the `skip-tests` profile:

```
mvnw clean deploy -Pprod,skip-tests
```

In PowerShell, use `.\mvnw.cmd`. In Eclipse, create a Maven Run Configuration with goals `clean deploy` and profile `prod` (or `prod,skip-tests` to skip the tests, or `prod,skip-tests,skip-publish-war` for a website-only change).

What it does:

- `clean`, `test` and `package` run as usual. A failing test stops the build before anything is deployed.
- The standard `install` and `deploy` steps (copying the WAR to the local Maven repository and publishing it to a Maven repository server) are skipped; this project has no repository server.
- In the `deploy` phase, Maven runs [deploy/deploy-prod.ps1](deploy/deploy-prod.ps1) `-SkipBuild`. It uploads the WAR over SSH and runs [deploy/jukeanator-deploy.sh](deploy/jukeanator-deploy.sh) on the server, which checks the upload, backs up the database, switches to the new WAR, restarts the application, and puts the previous WAR back if the new one does not start within four minutes. Once the new version is running, it publishes the WAR to the website's download folder, unless the `skip-publish-war` profile is used (it passes `-PublishWar false` to the script). Any failure fails the Maven build.

Requirements:

- SSH key access to the server under the name `jukeanator-prod` in `%USERPROFILE%\.ssh\config` (see "Production Server (Linux VPS)", Step 1, in [MasterConfig.md](MasterConfig.md)). No passwords or secrets are used, and none are stored in git.
- Windows PowerShell and the Windows OpenSSH client (`ssh`, `scp`), both included in Windows 10 and 11.

To deploy to another server, set the `JUKEANATOR_DEPLOY_HOST` environment variable to that server's name in the SSH config. Plain `mvnw deploy` without `-Pprod` never contacts the server. The same deploy can be run without Maven with `powershell -ExecutionPolicy Bypass -File deploy\deploy-prod.ps1` (add `-PublishWar false` for a website-only change). Details, the manual steps and rolling back are under "Updating the application" in [MasterConfig.md](MasterConfig.md).

## Website-only changes: skip publishing the WAR

A deploy copies the WAR twice:

- **Upload:** from this PC to `/opt/jukeanator/` on the server, where it is installed and runs the application and the website. This always happens.
- **Publish:** on the server, from `/opt/jukeanator/` to the public download folder `/var/lib/jukeanator/downloads/temp/`. This is the file customers get from the Download page (`download.html`), at `https://www.jukeanator.com/temp/jukeanator-engine-0.0.1-SNAPSHOT.war`.

When only the static website changed (the pages under `src/main/resources/static`), add the `skip-publish-war` profile to skip the publish step:

```
mvnw clean deploy -Pprod,skip-tests,skip-publish-war
```

The WAR is still uploaded, installed and restarted, because the website pages are packaged inside it; without the upload a website change would never go live. Only the publish step is skipped, so customers keep downloading the previous, unchanged application. Leave the profile out whenever the application itself changed (Java code, `application.yml`, the jukebox or web UI), so the download stays current.

# Running the Application

The application needs a Java 21 or later runtime and a media player (VLC, or Winamp on Windows). Installing both is described in [WindowsConfig.md](WindowsConfig.md) and [LinuxConfig.md](LinuxConfig.md). The environment variables it reads (`DISCOGS_CONSUMER_KEY`, `DISCOGS_CONSUMER_SECRET`, `JWT_SECRET`, and the database variables when MySQL is used) are described there and in [MasterConfig.md](MasterConfig.md). The Discogs key and secret and the JWT secret can also be set on the kiosk's Admin screen, under **Settings**, **Song Library** tab, where a **Generate** button creates the JWT secret.

## From the source tree

On Windows, in a Command Prompt in the project directory:

```
mvnw.cmd spring-boot:run "-Dspring-boot.run.arguments=--app.data-dir=C:\kiosk\data --app.config-dir=C:\kiosk\config"
```

On Linux:

```
./mvnw spring-boot:run "-Dspring-boot.run.arguments=--app.data-dir=$HOME/kiosk/data --app.config-dir=$HOME/kiosk/config"
```

In PowerShell, use `.\mvnw.cmd` instead of `mvnw.cmd`. `spring-boot:run` compiles the code but does not run the tests, so `-DskipTests` is not needed.

## From the WAR

```
java --enable-native-access=ALL-UNNAMED -Dfile.encoding=UTF-8 -jar jukeanator-engine-0.0.1-SNAPSHOT.war --app.config-dir=C:\kiosk\config --app.data-dir=C:\kiosk\data
```

## Externalized config (e.g. kiosk deployments)

By default the app seeds a `config/application.yml` (and sibling `data/`) next to the WAR on first run and reads overrides from there. To point it at a config directory somewhere else instead, pass `--app.config-dir` as a program argument (after the jar filename):

```
java --enable-native-access=ALL-UNNAMED -Dfile.encoding=UTF-8 -jar jukeanator-engine-0.0.1-SNAPSHOT.war --app.config-dir=C:\kiosk\config
```

For an Eclipse launch configuration, put these in the **Program arguments** box instead:

```
--app.data-dir=C:\kiosk\data --app.config-dir=C:\kiosk\config
```

Note the argument order: JVM options (`-D...`, `--enable-native-access=...`, etc.) come *before* `-jar <file>`, and everything after the jar filename is passed to the application. Putting `--app.config-dir` before `-jar` makes the Java launcher reject it as an unrecognized option.

On first run this seeds `C:\kiosk\config\application.yml` (with `app.data-dir` pre-set to the sibling directory `C:\kiosk\data`) if it does not already exist, then loads overrides from it. This is the same seeding behavior as the WAR-relative default, just rooted at the given directory instead.

# Running the Tests

Run the unit and integration tests with the Maven wrapper. On Linux:

```
./mvnw test
```

On Windows:

```
mvnw.cmd test
```

`./mvnw clean package` (without `-DskipTests`) runs the same tests before building the WAR. Some of the tests need a local MySQL server; see "Live Integration Tests".

## Live Integration Tests

Some tests run against a real local MySQL server: `JukeanatorEngineApplicationTests`, the `MySql*ApplicationTests` classes, the `*RepositoryJpaImplTest` classes, `SongLibraryRepositoryEquivalenceTest`, the `MasterSlave*IntegrationTest` classes and the `WebUiMaster*LifecycleTest` classes. They run with the normal `mvnw test` and need:

- MySQL 8.0 or later on `localhost:3306` (installation is described under "MySQL database" in [MasterConfig.md](MasterConfig.md)).
- A `jukeanator_test` database that the `jukeanator` user can access. The tests reset its tables, so never point them at a database holding real data.
- The `jukeanator` user's password in `DB_PASSWORD`, or the password `password` if `DB_PASSWORD` is not set (see `src/test/resources/application-test.yml`).

If the database and user were already created under "Master mode MySQL setup" in [MasterConfig.md](MasterConfig.md), nothing more is needed. Otherwise, create them with one command.

Linux (Mint):

```
sudo mysql -e "CREATE DATABASE IF NOT EXISTS jukeanator_test CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci; CREATE USER IF NOT EXISTS 'jukeanator'@'localhost' IDENTIFIED BY 'password'; GRANT ALL PRIVILEGES ON jukeanator_test.* TO 'jukeanator'@'localhost'; FLUSH PRIVILEGES;"
```

Windows (in a Command Prompt in `C:\Program Files\MySQL\MySQL Server 8.4\bin`; enter the `root` password when asked):

```
mysql -u root -p -e "CREATE DATABASE IF NOT EXISTS jukeanator_test CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci; CREATE USER IF NOT EXISTS 'jukeanator'@'localhost' IDENTIFIED BY 'password'; GRANT ALL PRIVILEGES ON jukeanator_test.* TO 'jukeanator'@'localhost'; FLUSH PRIVILEGES;"
```

If the `jukeanator` user already exists with another password, `CREATE USER IF NOT EXISTS` leaves that password unchanged; set `DB_PASSWORD` to it before running the tests.

## JFC/Swing GUI Functional Tests

These tests drive the real full-screen Swing UI, so they are excluded from the normal test run. The `gui-tests` profile runs every test and then the GUI tests (in a separate JVM), so the local MySQL test database is needed as for the normal tests (see "Live Integration Tests"). Run them on a machine with a display, and do not use the mouse or keyboard while they run. On Linux:

```
./mvnw test -Pgui-tests
```

On Windows:

```
mvnw.cmd test -Pgui-tests
```

# Getting Started

## Reference Documentation

For further reference, see the following:

* [Official Apache Maven documentation](https://maven.apache.org/guides/index.html)
* [Spring Boot Maven Plugin Reference Guide](https://docs.spring.io/spring-boot/4.0.4/maven-plugin)
* [Spring Web](https://docs.spring.io/spring-boot/4.0.4/reference/web/servlet.html)
* [HTTP Client](https://docs.spring.io/spring-boot/4.0.4/reference/io/rest-client.html#io.rest-client.restclient)
* [JDBC API](https://docs.spring.io/spring-boot/4.0.4/reference/data/sql.html)
* [Spring Data JPA](https://docs.spring.io/spring-boot/4.0.4/reference/data/sql.html#data.sql.jpa-and-spring-data)
* [Flyway Migration](https://docs.spring.io/spring-boot/4.0.4/how-to/data-initialization.html#howto.data-initialization.migration-tool.flyway)
* [WebSocket](https://docs.spring.io/spring-boot/4.0.4/reference/messaging/websockets.html)
* [Quartz Scheduler](https://docs.spring.io/spring-boot/4.0.4/reference/io/quartz.html)
* [Java Mail Sender](https://docs.spring.io/spring-boot/4.0.4/reference/io/email.html)

## Guides

The following guides illustrate how to use some features concretely:

* [Building a RESTful Web Service](https://spring.io/guides/gs/rest-service/)
* [Serving Web Content with Spring MVC](https://spring.io/guides/gs/serving-web-content/)
* [Building REST services with Spring](https://spring.io/guides/tutorials/rest/)
* [Accessing Relational Data using JDBC with Spring](https://spring.io/guides/gs/relational-data-access/)
* [Managing Transactions](https://spring.io/guides/gs/managing-transactions/)
* [Accessing Data with JPA](https://spring.io/guides/gs/accessing-data-jpa/)
* [Using WebSocket to build an interactive web application](https://spring.io/guides/gs/messaging-stomp-websocket/)

## Maven Parent overrides

Due to Maven's design, elements are inherited from the parent POM to the project POM. While most of the inheritance is fine, it also inherits unwanted elements like `<license>` and `<developers>` from the parent. To prevent this, the project POM contains empty overrides for these elements. If you switch to a different parent and want the inheritance, remove those overrides.

# Mobile App Packaging/Deployment

The JukeANator iPhone and Android apps are the same Web/Mobile UI that the server serves at `/app/` (`src/main/resources/static/app`), packaged as native apps with [Capacitor](https://capacitorjs.com/). There is one UI codebase; the `mobile` folder holds only the wrapper project. How the wrapper works is described in [docs/MobileApp.md](docs/MobileApp.md).

The whole procedure, from an empty Windows PC to each store, is summarized as a reusable master checklist for each platform: [docs/ios-app-store-master-checklist.md](docs/ios-app-store-master-checklist.md) (Capacitor, Apple Developer, App Store Connect, Codemagic, TestFlight) and [docs/android-google-play-master-checklist.md](docs/android-google-play-master-checklist.md) (Capacitor, Android Studio, Play Console, internal testing). The detailed store checklists remain the record of JukeANator's own answers and review arguments.

The app is built with the server URL `https://www.jukeanator.com` and the app ID `com.jukeanator.app`. The app ID is used as both the iOS bundle ID and the Android application ID, and it can never be changed once the app is uploaded to either store.

## Installation/Setup

This covers the Windows PC used to build the Android app and to prepare the iPhone app. The iPhone app is compiled, signed and uploaded by the cloud build service Codemagic, so no Mac is needed (see step 7 of "End-to-End Steps" below).

### Step 1: Install Node.js

Node.js runs JavaScript-based tools on the PC, much like a JDK runs Java tools. Capacitor's command-line tool needs it, and its package manager `npm` plays the role Maven plays for Java. In PowerShell:

```
winget install OpenJS.NodeJS.LTS
```

Close that PowerShell window and open a new one so it picks up the new PATH, then check the install. It should print v22 or later:

```
node --version
```

Alternatively, download the "LTS" Windows installer from nodejs.org and accept every default.

If PowerShell reports "npm.ps1 cannot be loaded because running scripts is disabled on this system", Windows' default execution policy is blocking the `npm.ps1` and `npx.ps1` wrapper scripts. Either type `npm.cmd` and `npx.cmd` instead of `npm` and `npx` (no settings change), or allow locally installed scripts for your Windows account once with `Set-ExecutionPolicy -Scope CurrentUser RemoteSigned` and open a new PowerShell window.

### Step 2: Install Android Studio

Android Studio is the IDE for Android apps (comparable to Eclipse). It also installs the Android SDK, the build tools and the phone emulator. In PowerShell:

```
winget install Google.AndroidStudio
```

Then complete its one-time setup:

1. Start Android Studio from the Start menu.
2. If it asks to import settings, choose "Do not import settings".
3. In the Setup Wizard, choose the "Standard" install type. Accept the license agreements (there are several: select each one in the list on the left and click Accept).
4. Click Finish and wait while it downloads the Android SDK (several GB).
5. When the welcome screen appears, setup is done. Do not create a project; Capacitor generates one in the next step.

Android Studio installs to `C:\Program Files\Android\Android Studio`, which is where Capacitor expects it, so no environment variables are needed.

If the Setup Wizard was skipped or cancelled, the SDK is never downloaded, and opening a project shows a "Select SDKs" dialog asking for the path to the Android SDK. Click Cancel, then open the SDK Manager (Tools, SDK Manager; or "More Actions", SDK Manager on the welcome screen). Next to "Android SDK Location", click Edit, keep the suggested location `%LOCALAPPDATA%\Android\Sdk` (that is, `C:\Users\<you>\AppData\Local\Android\Sdk`), click Next, accept the licenses, and click Finish to download it. Then run "Sync Project with Gradle Files" (the elephant icon at the top right).

### Step 3: Create the Android project

Run these once, in PowerShell, from the `mobile` folder. The two `npm install` commands download the current Capacitor release and record its version in `mobile/package.json`; `npx cap add android` generates the native project in `mobile/android`, which should be committed to git.

```
cd C:\dev-wks\projects\jukeanator-engine\mobile
npm install @capacitor/core @capacitor/android @capacitor/ios
npm install -D @capacitor/cli
npm run sync-web
npx cap add android
```

The iOS project, `mobile/ios`, was generated the same way with `npx cap add ios` on 2026-12-04 and is committed, so it does not need to be added again. After cloning, `npm install` in `mobile` is enough.

### Step 4: Open the project in Android Studio

From the `mobile` folder:

```
npm run android
```

This copies the current web UI into the app (`npm run sync-web`), updates the native project (`cap sync`), and opens it in Android Studio. The first time, Android Studio runs a "Gradle sync" (Gradle is its build tool, similar to Maven) that takes several minutes; progress shows in the bottom status bar.

The first sync fails with "Incompatible Gradle JVM version" if Gradle runs on Java 25: the Gradle version in Capacitor's Android project (8.14.3) cannot run on Java 25, and current Android Studio releases bundle a JDK 25 (its `jbr` folder), as does this PC's own JDK. Gradle needs a JDK 21, which Android Studio can download once:

1. Open File, Settings, Build, Execution, Deployment, Build Tools, Gradle.
2. Open the "Gradle JDK" dropdown and choose "Download JDK...".
3. Set Version to 21 and Vendor to "Eclipse Temurin" (or "JetBrains Runtime"), keep the suggested location, and click Download.
4. When the download finishes, make sure the new JDK 21 is selected as "Gradle JDK", click OK, then click "Sync Project with Gradle Files" (the elephant icon at the top right).

This affects only the Android build; `JAVA_HOME` and the JDK used by Maven for the server stay unchanged.

### Step 5: Run the app

Before testing, the server the app talks to must have the CORS change in `SecurityConfig` deployed (see "Deploying to the Production Server" above). Without it the app opens but shows no music. To test against a server without HTTPS, such as the dev server on this PC, open Settings in the app and set the Private Server URL to the PC's network address, for example `http://192.168.1.226:8080` (on the phone, `localhost` means the phone itself). The Android app allows plain-http servers for this (`android:usesCleartextTraffic` in `AndroidManifest.xml` and `allowMixedContent` in `mobile/capacitor.config.json`), and it loads that server's images through `fetch()`, because its WebView does not show `http://` images on its `https://localhost` page. Add Funds is not available on a server without HTTPS.

On a real Android phone (recommended; this PC has 8 GB of RAM, and Android Studio plus the emulator use most of it):

1. On the phone, open Settings, About phone, and tap "Build number" seven times to enable Developer options.
2. Open Settings, System, Developer options, and turn on "USB debugging".
3. Connect the phone by USB and tap "Allow" on the phone's prompt.
4. In Android Studio, select the phone in the device list at the top and click the green Run button.

On the emulator:

1. In Android Studio, open the Device Manager (phone icon on the right edge) and click "+", then "Create Virtual Device".
2. Pick a Pixel phone, choose the recommended system image (it downloads), and click Finish.
3. Select it in the device list and click the green Run button.

### Day-to-day workflow

After any change to the web UI under `src/main/resources/static/app`, run `npm run android` from the `mobile` folder again and click Run in Android Studio. Never edit files in `mobile/www`; that folder is regenerated on every sync. To build against a server other than production, set `JUKEANATOR_API_BASE_URL` for that run, for example in PowerShell:

```
$env:JUKEANATOR_API_BASE_URL = 'https://test.example.com'; npm run sync
```

When a plugin has been added or upgraded (any change to `mobile/package.json`, including one pulled from git), first run `npm.cmd install` in the `mobile` folder, then sync. Every npm command here runs in `mobile`; in the repository root, `npm install` fails with "Could not read package.json" (ENOENT). Commit the updated `mobile/package-lock.json` with the plugin change, because Codemagic's iOS build runs `npm ci`, which installs exactly what the lock file lists. Use `npm run sync` (or `npm run android`), not `cap sync` alone, which skips copying the web UI.

```
cd C:\dev-wks\projects\jukeanator-engine\mobile
npm.cmd install
npm.cmd run sync
```

`npm run android` and `npm run sync` also update the iOS project in `mobile/ios`. To publish a web UI change to the iPhone app, commit and push `mobile/ios` after the sync, then start an iOS build in Codemagic (step 7). If the sync prints "does not have a Package.swift" for a plugin, that plugin is left out of the iOS build; upgrade or replace it.

### Test build on your own phone (debug build over Wi-Fi)

To try a change on a real Android phone before making a Google Play release, build a debug APK and install it over Wi-Fi with `adb`, the Android Debug Bridge. No USB cable and no Android Studio window are needed. `adb` comes with the Android SDK (Step 2) and is not on the PATH: it is `%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe`.

One-time phone setup (wireless debugging):

1. Enable Developer options on the phone (Step 5, item 1).
2. Connect the phone to the same Wi-Fi network as the PC.
3. Open Settings, System, Developer options, and turn on "Wireless debugging". Tap it, then tap "Pair device with pairing code"; the phone shows an IP address with a port, and a six-digit code.
4. On the PC, run `adb pair <IP>:<port>` (with the full path to `adb.exe` above) using the address the phone shows, and enter the code.
5. Run `adb devices`. The phone appears as `adb-<serial>-<id>._adb-tls-connect._tcp ... device`. After a reboot or a Wi-Fi change it usually reconnects on its own; if it does not, turn Wireless debugging off and on again.

First, copy the current web UI into the Android project:

```
cd C:\dev-wks\projects\jukeanator-engine\mobile
npm.cmd run sync
```

Then build the debug APK. Gradle needs a JDK 21 (see Step 4), so set `JAVA_HOME` for this PowerShell window only:

```
cd C:\dev-wks\projects\jukeanator-engine\mobile\android
$env:JAVA_HOME = 'C:\Users\jukeanator\.jdks\jbr-21.0.11'
.\gradlew.bat assembleDebug
```

The first build takes a few minutes; later builds take less than a minute. The APK is `mobile\android\app\build\outputs\apk\debug\app-debug.apk`.

Next, check which copy of the app is on the phone:

```
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
& $adb shell pm list packages -i com.jukeanator.app
```

If it prints `installer=com.android.vending`, the phone has the Google Play version. Google Play signs it with its own key, so the debug build cannot be installed over it: uninstall it first. This erases the app's data on the phone (sign-in, Private Server URL and Biometric Login setting), so you need to sign in again afterwards.

```
& $adb uninstall com.jukeanator.app
& $adb install app\build\outputs\apk\debug\app-debug.apk
```

If an earlier debug build is already installed, replace it in place instead; this keeps the app's data:

```
& $adb install -r app\build\outputs\apk\debug\app-debug.apk
```

To go back to the Google Play version later, uninstall the debug build (`adb uninstall com.jukeanator.app`), then install the app from the Play Store again.

A debug build can also be inspected while it runs: with the phone connected, open `chrome://inspect` in Chrome on the PC and click "inspect" under the JukeANator WebView to see its console, network requests and page. Release builds from Google Play cannot be inspected this way.

## End-to-End Steps

The complete path from the current state to both apps being available in the stores. Steps marked "done" are already in the code base.

### 1. Prepare the web UI and server (done)

- The web UI reads the server URL from `src/main/resources/static/app/js/config.js` and uses it for all REST calls, the websocket and server-hosted images. It is empty for the browser.
- `SecurityConfig` allows cross-origin API calls from the app origins `capacitor://localhost` (iOS) and `https://localhost` (Android); override with the property `app.cors.allowed-origins`.
- The Capacitor project files are in `mobile` (`package.json`, `capacitor.config.json`, `scripts/sync-web.mjs`).

### 2. Deploy the server change to production

- Deploy with `mvnw clean deploy -Pprod` (see "Deploying to the Production Server"). The apps talk to `https://www.jukeanator.com`, so nothing works in them until production has the CORS change.

### 3. Build and test the Android app

- Follow "Installation/Setup" above.
- Test every screen against production: browsing, search, sign up, sign in, queueing songs, playlists, live queue updates, and the location picker.
- Done 2026-11-26: release 1 (1.0, `versionCode` 1) is in Google Play internal testing, available to the "JukeANator testers" list. Increase `versionCode` for every later upload. Details in [docs/google-appstore-submission-checklist.md](docs/google-appstore-submission-checklist.md), Part 2.

### 4. Make the app work well on a phone

- App icon and splash screen (done for Android and iOS): the icon is the "J" from the JukeANator wordmark and the splash screen is the whole wordmark, both on black. See "App icon and splash screen" in [docs/MobileApp.md](docs/MobileApp.md). The iOS images were generated on Windows with `npm run assets -- --ios`.
- iOS permission texts (done): the location, microphone and speech-recognition prompts and the export-compliance flag are in `mobile/ios/App/App/Info.plist`. See "iOS project settings" in [docs/MobileApp.md](docs/MobileApp.md).
- Voice search plugin (done): upgraded to `@capacitor-community/speech-recognition` 8.0.0, because 7.x was left out of the iOS build. The Android release already in Google Play internal testing (1.0, `versionCode` 1) was built with 7.0.1 and is not affected. Retest voice search on the Android phone before the next Android upload (`versionCode` 3), the first Android build with 8.0.0. This is deferred while the iPhone app is the priority.
- Payments: test Add Funds inside the app. Card entry (Braintree Hosted Fields) should work as-is; PayPal, Venmo and Google Pay may need native Capacitor plugins, because they switch to other apps or open pop-up windows. Production Braintree keys must be set on the server first.
- Native features, which make the app more useful and help pass Apple's review (Apple rejects apps that are only a website in a wrapper): the Capacitor Geolocation plugin for the geo-fence, a barcode scanner for jukebox QR codes, and push notifications (for example "your song is up next").
- Optional: open email verification links in the app instead of the phone's browser (Android App Links and iOS Universal Links).

### 5. Decide how purchased credits are presented

- Apple and Google exempt payments for physical services from in-app purchase (Apple guideline 3.1.3(e)), which is why Braintree can be used instead, avoiding the 15 to 30 percent store commission.
- Credits are tied to one location (done; see [docs/per-location-accounts.md](docs/per-location-accounts.md)). Add Funds buys credits for the selected location, the screen says they can be used only there, and the purchase is recorded in that location's financial ledger like a card-reader payment. This presents credits as prepaid song plays on one physical jukebox at one venue, rather than virtual currency, which would require Apple and Google in-app purchase.
- Before building the store submission, describe the model to Apple (App Review contact or a pre-submission question) and get an answer in writing.

### 6. Create the store accounts

- Google Play Console (done 2026-11-26, organization account): 25 USD one-time, at play.google.com/console. A personal account must run a closed test with at least 12 testers for 14 days before the app can be published; an organization account does not, but needs a D-U-N-S number.
- Apple Developer Program: 99 USD per year, at developer.apple.com. Enroll as the organization Digital Jukebox Technologies, L.L.C., with the same D-U-N-S number as Google Play. Verification usually takes a few business days and can take about two weeks, so start early. In order:
  - (done 2026-12-05) Check that Apple's D-U-N-S lookup tool (developer.apple.com/enroll/duns-lookup) finds the company, with the legal name exactly as in the Dun & Bradstreet record.
  - (done 2026-12-05) Create an Apple Account for `tom.myers@jukeanator.com` with two-factor authentication, separate from any personal Apple Account.
  - (done) Enroll at developer.apple.com/programs/enroll (or in the Apple Developer app on an iPhone) as Company / Organization. Submitted on the website on 2026-12-05 (enrollment ID P7M7327R67) and accepted by Apple on 2026-12-06.
  - (done 2026-12-07) Sign in at developer.apple.com/account, accept the Apple Developer Program License Agreement, and pay the 99 USD membership fee.
  - (done 2026-12-07) Apple processes the payment, which can take up to 48 hours. Here the membership was active the same day: App Store Connect opened as Digital Jukebox Technologies, L.L.C. with an empty Apps list.
  - (done 2026-12-07) Team ID: **6HGC365Y5V**, on the Membership details card of the Account page at developer.apple.com/account.
  - (done 2026-12-07) In App Store Connect (top menu, •••, Business), the EU trader status is declared as **Trader**, as on Google Play, and shows as Active.
  - (done 2026-12-07) In the Apple developer account, the App ID `com.jukeanator.app` (description JukeANator, no capabilities yet) is registered.
  - (done 2026-12-07) In App Store Connect, the app record JukeANator is created (company name JukeANator, SKU `jukeanator-ios`), Apple ID **6844036861**.
  - (done 2026-12-07) App Store Connect API key for Codemagic: Team Key `Codemagic`, App Manager access, Key ID `Y9RVVQX37S`, Issuer ID `879bb04c-fa15-46a7-bc61-4f4d2c1f7d47`. The key file `AuthKey_Y9RVVQX37S.p8` (downloadable only once) is in `C:\Users\jukeanator\keystores\`, next to the Android upload keystore, and never goes in git. Keep a backup copy.
  - Next: the Codemagic setup in step 7.
  - Click-by-click steps: [docs/apple-appstore-submission-checklist.md](docs/apple-appstore-submission-checklist.md), Part 12.
- Both stores require a privacy policy URL (`https://www.jukeanator.com/privacy_policy.html` exists) and an in-app way to delete the account (already in the Profile screen).

### 7. Build the iPhone app with Codemagic

- The iOS project (`mobile/ios`), its icons and splash screens, and its permission texts were prepared on Windows (done). Apple's build tools run only on macOS, so the cloud service [Codemagic](https://codemagic.io) compiles the app on its Macs, signs it, and uploads it to TestFlight.
- The build is defined in [codemagic.yaml](codemagic.yaml) at the repository root (workflow "iOS TestFlight", started by hand). Codemagic builds what is on GitHub, so commit and push first.
- One-time setup, after the Apple steps in step 6. Click-by-click steps are in [docs/apple-appstore-submission-checklist.md](docs/apple-appstore-submission-checklist.md), Part 11, section 5. In order:
  - Commit and push `codemagic.yaml`, `mobile/ios` and the `mobile/package.json` and `package-lock.json` changes.
  - Sign up at codemagic.io with "Sign up with GitHub" (account `fctdm02`), and let the Codemagic GitHub App access only `jukeanator-engine`. The free plan needs no credit card.
  - Add the repository as an application, and choose `codemagic.yaml` as its configuration.
  - (done 2026-12-07) Under Settings, Integrations, Developer Portal, the API key is uploaded with its Key ID and Issuer ID, named `JukeANator App Store Connect` (the name `codemagic.yaml` expects).
  - (done 2026-12-07) Under Code signing identities, an Apple Distribution certificate is generated (`jukeanator_apple_distribution.p12` in `C:\Users\jukeanator\keystores\`, password kept outside git; expires 2027-12-07). The App Store provisioning profile `JukeANator App Store` for `com.jukeanator.app` was created at developer.apple.com and fetched into Codemagic.
  - (done 2026-12-07) `APP_STORE_APPLE_ID` in `codemagic.yaml` is set to the app's numeric Apple ID, 6844036861. Push it with the other changes.
  - (done 2026-12-07) Start a build of the "iOS TestFlight" workflow on `main`. The first signed build (commit 5149fc1) finished in 2 min 40 s and uploaded to App Store Connect.
  - (done 2026-12-07) In App Store Connect (Apps, JukeANator, TestFlight tab), build 1 was processed within minutes ("Ready to Submit", no export-compliance question). An internal group "JukeANator testers" was created with automatic distribution on, so every new Codemagic build reaches it, and Thomas Myers was added as a tester.
  - (done 2026-12-07) The invitation email was forwarded to a housemate with an iPhone, who installed TestFlight with their own Apple Account, accepted the invitation and opened the app; it started and appeared to work. Thorough testing is still to do.
- Testing: Windows has no iPhone simulator, so test each build on a real iPhone with the TestFlight app. Most of the UI can be checked first in a desktop browser. Still to test on an iPhone: voice search, the location prompt, the Add Funds payment methods inside the app, and the layout around the notch.
- Testers: internal testers must be App Store Connect users of the team (up to 100), and each invitation link works once, for the Apple Account that redeems it. For anyone else, create an External Testing group; after a one-time Beta App Review, invite by email or share a public TestFlight link. Apple sets no minimum number of testers or testing period before App Store submission, unlike Google Play's closed-test rule for new personal accounts.
- A Mac is optional. One running a current macOS with Xcode can still build and run the app directly (`npm install`, then `npm run ios` from `mobile`, then Run in Xcode), and is the only way to use the iPhone simulator or inspect the app's page with Safari. Part 3 of the Apple checklist covers setting one up.

### 8. Prepare the store listings

- App name, short and full description, category (Music or Entertainment), screenshots for the required phone sizes, the app icon, the privacy policy URL, and a support URL.
- Store privacy questionnaires: Google's Data safety form and Apple's App Privacy section. Data collected includes email address, purchase history and, when the geo-fence is used, location.
- Content rating questionnaires in both consoles.
- Apple review notes: explain that purchases pay for song plays on a physical jukebox at a venue, processed by Braintree, and attach a short video showing a song bought in the app playing on the jukebox. Provide a demo account the reviewer can sign in with.

### 9. Build signed release versions and upload

- Android: in Android Studio, Build, Generate Signed App Bundle, Android App Bundle. Create the upload keystore when prompted and store it and its passwords somewhere safe outside git; losing it blocks future updates. Upload the `.aab` file to a closed testing track in the Play Console, then promote it to production after testing.
- iPhone: start the "iOS TestFlight" build in Codemagic (step 7), which uploads the signed app to App Store Connect. Test it with TestFlight, then select that build for the version in App Store Connect and submit it for review.
- For every later release, increase the version. Android: `versionCode` and `versionName` in `mobile/android/app/build.gradle`. iOS: `MARKETING_VERSION` (both lines) in `mobile/ios/App/App.xcodeproj/project.pbxproj`; Codemagic sets the build number itself.

### 10. After approval

- Set `mobile-app.ios-store-url` and `mobile-app.android-store-url` in the production `application.yml` (`/var/lib/jukeanator/config/application.yml`) and restart the application. The `/get-app` QR codes on the home page and marquees then send iPhones and Android phones to the JukeANator listings. Until then (store URL blank), `GetAppController` sends them to the Web/Mobile UI at `/app/`, which the phone can add to its home screen as an app. Everyone else, crawlers included, always goes to the home page `/`, never to `/app/`.
- Also change the App Store and Google Play badge links under the QR code in `src/main/resources/static/index.html` (marked with a TODO comment) to the listings, then deploy.
- Web UI changes reach app users only after a new app version is built and published (step 9), because the UI is bundled into the app. Server-only changes take effect immediately.
