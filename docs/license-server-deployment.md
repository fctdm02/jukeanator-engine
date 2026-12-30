# License server and www.jukeanator.com deployment (master mode)

In production a jukeanator-engine **master** instance replaces the legacy JSP site
(`C:\dev-wks\projects\jukeanator.com`). The single WAR serves:

- `/` and `/*.html`, `/assets/**`, `/images/**`: public marketing site (ported from the legacy
  JSP pages)
- `/app/`: Web/Mobile jukebox UI (Braintree Add Funds), so `https://www.jukeanator.com/app/` in
  production (`/app` redirects there). It starts with a location picker, since master serves
  every location. The root URL `/` is the marketing home page, not the jukebox UI.
- `/FrontController`, `/servlet/FrontController`: legacy license protocol used by MP3Jukeboxx
  installs **and** jukeanator-engine standalone/slave instances
- `/temp/**`: legacy auto-update downloads, served from `license-server.downloads-dir`. The
  legacy site's Java Web Start downloads (`/webstart/**`, `webstart.html`) are not carried over
- `/admin/licenses.html` + `/api/admin/licenses/**`: license administration (ADMIN role)
- `/admin/activity.html` + `/api/admin/activity/**`: user activity from the onsite jukeboxes,
  the website and the mobile app, with client IP address, hostname and (when signed in) the
  username (ADMIN role)
- `/queue_admin.html` + `/api/locations/*/song-queue/admin/**`: queue admin page for one chosen
  location: view, reorder, remove and flush the song queue, and search for and add songs without
  using credits (ADMIN role; also works on standalone/slave jukeboxes). See
  [queue-admin-page.md](queue-admin-page.md)
- `/api/**`, `/ws`, `/ws-slave`: existing engine APIs (unchanged)

The design, the legacy scheme analysis, the decisions and the open items are in
[license/legacy-licensing-design.md](license/legacy-licensing-design.md).

Legacy MP3Jukeboxx clients hardcode `http://www.jukeanator.com/FrontController?command=…` and
compare the replies byte for byte. The replacement keeps the URLs, parameter decoding, content
types and response bodies identical (see `LegacyFrontController`), so the switch is transparent to
them.

## Hosting requirements (to confirm with Mochahost)

- **Java 21 or later** (Java 25 also fine). The project is built for Java 21.
- **Apache Tomcat 11.x.** Spring Boot 4 targets Jakarta EE 11 / Servlet 6.1; Tomcat 9 (`javax.*`)
  and Tomcat 10.1 (Servlet 6.0) will not run it. Alternatively, the WAR runs stand-alone with
  `java -jar` behind the host's Apache httpd reverse proxy.
- **MySQL 8.x** (or a MySQL-compatible MariaDB 10.6+; MySQL is the tested vendor).
- **SMTP** credentials for outgoing mail (receipts, account verification, contact form).
- **TLS certificate** for `www.jukeanator.com` and `jukeanator.com` (needed for Braintree and the
  web UI).
- The WAR deployed as **`ROOT`** (context path `/`). Legacy clients call `/FrontController` at the
  root.
- **Plain HTTP must keep working** for `/FrontController`, `/servlet/FrontController` and
  `/temp/**`. Legacy clients cannot follow a redirect to HTTPS. Do not enable a site-wide
  "force HTTPS" rule; if the host's panel only offers a global switch, exempt these paths.
- A writable folder outside the webapp for `license-server.downloads-dir`.
- Enough memory for the JVM (512 MB heap is plenty for master mode, which runs headless).

## Configuration

Start from `docs/application-master-mode.yml` (which sets `app.mode: master`,
`app.ui-enabled: false`, `app.repository-type: jpa`) and set at least:

```yaml
spring:
  datasource:
    url: jdbc:mysql://localhost:3306/jukeanator_engine
    username: ...
    password: ...          # from an environment variable, never committed
  mail:
    host: ...
    username: ...
    password: ...

license-server:
  time-zone: America/Detroit
  downloads-dir: /home/jukeanat/jukeanator_data/downloads
  legacy-jar-path: ~        # defaults to <downloads-dir>/temp/MP3Jukeboxx.jar
  latest-engine-version: ~  # e.g. 1.0.0 -- reported to engine clients
  engine-download-url: ~
  feedback-recipients: support@jukeanator.com

email:
  verification-base-url: https://www.jukeanator.com
```

### Downloads folder

Copy the legacy files that are not in git into `downloads-dir`:

```
downloads/
  temp/
    MP3Jukeboxx.jar           # the LAST legacy build -- keep it frozen (see below)
    kiosk.zip
    jackson-*.jar, jna-3.5.2.jar, platform-3.5.2.jar, vlcj-2.4.1.jar
    messages_*.properties
    discid.exe
    jukeanator-engine-0.0.1-SNAPSHOT.war   # written by every deploy, not copied by hand
```

The website's Download page (`download.html`) links to `jukeanator-engine-0.0.1-SNAPSHOT.war`.
`deploy/jukeanator-deploy.sh` copies the running WAR there after each successful deploy (see
"Updating the application" in `MasterConfig.md`). The setup instructions that `JukeANatorReadme.txt`
used to give are now the website's Windows and Linux setup guides (`windows_setup.html`,
`linux_setup.html`), generated from `WindowsConfig.md` and `LinuxConfig.md` by
`tools/setup-guides/generate.sh` (run it after editing either guide).

**Keep `MP3Jukeboxx.jar` frozen.** Legacy clients compare the date of this file
(`getJukeANatorBuildDate`, format `MM-dd-yyyy`) with their own build date and re-download on *any*
difference. Copying the jar with a new timestamp makes every legacy install update itself. Copy it
in a way that preserves the original modification time (`cp -p`, or `touch -d` afterwards).

## Cutover

**Step 1.** Rotate the legacy database password: it is hardcoded in jukeanator.com's
`DatabaseUtil` and committed to git.

**Step 2.** Create the MySQL schema and start the master instance once, so Flyway creates the
tables.

**Step 3.** Load a fresh dump of the legacy database into a scratch schema `legacy_jukeanator` and
run `docs/license/legacy-import.sql` against the engine schema. Compare the row counts it prints.

**Step 4.** Create an administrator account for the web UI (used to sign in to
`/admin/licenses.html`).

**Step 5.** Copy the downloads folder (see above).

**Step 6.** Smoke test against the new host before switching DNS:

```bash
curl -i "http://NEW_HOST/FrontController?command=heartbeat&licenseType=1&serialNumber=TEST&customerEmail=test%40example.com"
curl -i "http://NEW_HOST/FrontController?command=getJukeANatorBuildDate"
```

The first must answer `OK` followed by 49 `a` characters (`text/html;charset=ISO-8859-1`); the
second must print the legacy jar's date.

**Step 7.** Point `www.jukeanator.com` and `jukeanator.com` at the new host.

**Step 8.** Watch the log for `Provisioned`, `Subscription check` and heartbeat activity from the
field.

## Customer administration

Use `/admin/licenses.html` (or the `/api/admin/licenses` endpoints):

- **New customer:** name, email, passcode (stored as the SHA-1 the clients send), license type,
  available licenses. Customers provision each computer themselves from the registration screen
  using their email and passcode; each new computer consumes one available license.
- **Renew a subscription:** "+1 year" on the machine extends its paid-through quarter by four
  quarters, counting from the current quarter if the subscription has lapsed. Clients reject a
  paid-through quarter more than four quarters ahead of today (legacy client rule), so "+1 year"
  only works once the current paid-through quarter has been reached. For an early renewal, use
  "Set quarter" to set it to at most four quarters ahead and record the remaining credit in the
  customer notes.
- **Revoke:** a revoked customer or machine is refused provisioning and fails the subscription
  check (legacy reply `REVOKED…`).

### Renewing a jukebox that has no internet connection

An offline jukebox cannot fetch its renewal, so create its `ExtendCode.CTL` and email it:

1. Renew the machine in `/admin/licenses.html` as usual, and note its email, serial number and
   paid-through quarter.
2. In Eclipse, open `ExtendCodeGenerator` (`src/test/java`, package `domain.license.legacy`),
   choose Run As, Java Application, and answer the three prompts in the Console view. It is under
   `src/test` so that it never ships in the customer WAR.
3. Email the `ExtendCode.CTL` it writes under `C:\extendcodes\<email>\<serial number>`.
4. The customer replaces the existing `ExtendCode.CTL` in the folder that holds `JukeANator.CTL`
   (normally `C:\kiosk\data`; `C:\kiosk` for the legacy application) and restarts the jukebox.

The file only works on the computer with that serial number, and the email must match the one
registered on the jukebox (the legacy application also compares upper/lower case).

License types: `R`/`A` subscription (legacy "ASCAP mode"; remote / standalone), `C` commercial,
`P` professional (non-commercial), `L` lite.

## Client configuration (standalone and slave instances)

Instances check their license at startup and then in the background (see the `license:` block in
`application.yml`). The license files (`JukeANator.CTL`, `ExtendCode.CTL`) are looked up in
`license.directory`, or, when blank, in `app.data-dir`, the working directory, then `C:\kiosk`, the
same places the legacy application used, so existing customers' files keep working. The license
server is always the master instance, at `app.master-instance-url` (there is no separate license
server setting).

A subscription instance (`R`/`A`) without a valid `ExtendCode.CTL` runs as Professional until the
subscription is renewed; a commercial perpetual (`C`) instance needs no extend code.

For testing, `license.demote-to-trial`, `license.demote-to-lite` and
`license.demote-to-professional` run an instance as a lower tier than its key, so one Commercial
key can exercise every tier. They never raise the tier, the lowest one set wins, and the license
type reported to the server is unchanged. Leave all three `false` on customer machines. Details:
[license/legacy-licensing-design.md](license/legacy-licensing-design.md).
