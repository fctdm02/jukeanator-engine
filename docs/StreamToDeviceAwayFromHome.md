# Stream to Device Away from Home with Tailscale

This guide explains how to listen to a home jukebox from anywhere, for example in the car, using **Stream to Device** and **Tailscale**.

## What this guide covers

Stream to Device plays the song the jukebox is playing on a phone or tablet, in step with the jukebox. At home, the phone reaches the jukebox over the home Wi-Fi. Away from home, the phone needs a path back to the jukebox computer across the internet.

**Tailscale** provides that path. It is a private network for your own devices:
- Your phone and the jukebox computer join the same private network.
- Each device gets its own fixed address, of the form `100.x.y.z`, which works at home, on cellular data and on any other Wi-Fi network.
- Nothing is opened on your internet router, and the jukebox is never visible to the public internet.
- All traffic between your devices is encrypted.

Tailscale is the recommended approach. If it becomes a problem, the section "Alternative: port forwarding with Caddy" at the end of this guide describes another approach, which makes the jukebox reachable from the internet at an HTTPS address. For a jukebox computer that runs Linux Mint, see "Alternative: Caddy on a Linux Mint jukebox computer" after it.

## Requirements

- **A standalone jukebox in the home** with a **Professional (non-commercial) license**. Stream to Device is offered only on a Professional jukebox. It is never offered by the jukeanator.com server, and never on the jukebox computer itself, which already plays the music.
- **Stream to Device turned on by the jukebox's administrator.** It is off by default, since every stream uses the home's upload bandwidth. See "Turn on Stream to Device" in Part 2.
- **The jukebox computer stays on**, connected to the internet, and does not go to sleep.
- **The JukeANator app** on each phone or tablet: Android from Google Play, or iPhone and iPad from the App Store. The app keeps playing with the screen off or while you use other apps (such as navigation). A web browser can also be used, but a browser may stop the music when the page is in the background, so the app is recommended in the car.
- **A JukeANator account on the home jukebox** for each listener. Accounts belong to each server, so an account on jukeanator.com does not sign in to the home jukebox. Stream to Device requires signing in.
- **A Tailscale account.** The free Personal plan is enough for a household.
- **The jukebox's port number.** This guide uses `8095` as the example. The port is set by `server.port` in the jukebox's external `application.yml`. That setting is not in the file by default, and without it the jukebox uses port `8080`. When **Enable Stream to Device** is turned on in the Settings screen (Song Player tab), a **Server port** field appears below it; saving there writes `server.port`, and also `server.forward-headers-strategy: native`, to the external `application.yml` (both take effect after a restart). Use your own port wherever this guide shows `8095`.

## Download links

- **Tailscale for Windows** (the jukebox computer): https://tailscale.com/download/windows
- **Tailscale for Android:** https://play.google.com/store/apps/details?id=com.tailscale.ipn
- **Tailscale for iPhone and iPad:** https://apps.apple.com/app/tailscale/id1470499037
- **All Tailscale downloads** (macOS, Linux and others): https://tailscale.com/download
- **Tailscale admin console** (manage devices and settings): https://login.tailscale.com/admin/machines
- **JukeANator app:** search for JukeANator in Google Play or the App Store.

## Part 1: Create the Tailscale account

1. Open https://login.tailscale.com/start in a web browser.
2. Choose how to sign in: Google, Microsoft, Apple or GitHub. Tailscale uses that sign-in as the account; it does not store a separate password.
3. Use the same sign-in on every device in this guide. All devices signed in to the same account join the same private network automatically.
4. When asked about plans or purpose, choose personal use. The free Personal plan applies.

Choose a sign-in that will remain available for a long time, such as the household's main Google or Microsoft account. Losing access to it means losing access to the Tailscale network's settings.

To let other people in the household use their own sign-in instead, see "Adding other listeners" near the end of this guide.

## Part 2: Set up the jukebox computer

### Install and sign in

1. On the jukebox computer, download Tailscale for Windows from https://tailscale.com/download/windows and run the installer.
2. When installation finishes, the Tailscale icon appears in the system tray, near the clock. It may be under the up-arrow of hidden icons.
3. Click the icon and choose **Log in**. A browser window opens.
4. Sign in with the account from Part 1 and approve the device.
5. Click the tray icon again. It should show **Connected**, and list this computer with its Tailscale address, `100.x.y.z`.

Write down the address. It belongs to this computer and does not change, as long as the computer is not removed from the Tailscale network. It is also shown in the admin console under **Machines**.

### Keep Tailscale always on

Tailscale on Windows runs as a background service that starts with Windows. A few settings make sure it stays connected with nobody at the keyboard:

1. **Run unattended:** click the tray icon, open **Settings** (on some versions, **Preferences**), and turn on **Run unattended**. Without it, Tailscale disconnects when the Windows user signs out, and does not connect after a restart until someone signs in.
2. **Allow incoming connections:** in the same menu, make sure **Allow incoming connections** is on. If it is off, the phone cannot reach the jukebox.
3. **Disable key expiry:** open https://login.tailscale.com/admin/machines, find the jukebox computer, click the "..." menu at the end of its row, and choose **Disable key expiry**. Otherwise Tailscale asks this computer to sign in again every 180 days, and phones lose the connection until someone does.
4. **Optional, a clear name:** in the same "..." menu, choose **Edit machine name** and enter a name such as `jukebox`. This only makes the device list easier to read; this guide uses the address, not the name.

### Keep the computer awake

The jukebox computer must not sleep or hibernate. In Windows **Settings**, open **System**, then **Power** (or **Power & battery**), then **Screen and sleep**. Set **When plugged in, put my device to sleep after** to **Never**. Turning off the screen is fine.

### Allow the jukebox port through Windows Firewall

Windows often treats the Tailscale connection as a **public** network, so an existing firewall rule for the jukebox may not cover it. Add a rule that allows the jukebox's port, but only from devices on your Tailscale network.

Open PowerShell as administrator (right-click the Start button, then **Terminal (Admin)** or **Windows PowerShell (Admin)**) and run:

```powershell
New-NetFirewallRule -DisplayName "JukeANator over Tailscale" -Direction Inbound -Protocol TCP -LocalPort 8095 -RemoteAddress 100.64.0.0/10 -Action Allow
```

The address range `100.64.0.0/10` is the range Tailscale uses, so the rule admits only your own Tailscale devices. If the port is not 8095, change it in the command.

### Turn on Stream to Device

Stream to Device is off until the jukebox's administrator turns it on. Two settings control it:
- **Enable Stream to Device** (`song-player.enable-stream-to-device`): off by default. Turn it on to allow streaming.
- **Maximum concurrent streams** (`song-player.max-concurrent-streams`): how many devices may stream at the same time; 1 by default. It counts devices, not users: one person streaming on a phone and a tablet uses two.

Change them on the jukebox's own Settings screen, in the song player settings; they take effect at once, with no restart. Alternatively, add them to the `song-player` section of the jukebox's external `application.yml` and restart the jukebox:

```yaml
song-player:
  enable-stream-to-device: true
  max-concurrent-streams: 2
```

Each stream sends whole song files, about 5 to 10 MB per MP3 song and 25 to 40 MB per FLAC song, over the home's upload bandwidth. Set the maximum with the home's upload speed in mind.

When the maximum is reached, another device that tries to stream is told that the maximum number of devices are already streaming. A device's place is freed as soon as Stream to Device is turned off on it, or about 2 minutes after it stops checking in (for example, when the phone loses its connection).

### Check the jukebox's settings

No other jukebox setting is needed for Tailscale. The jukebox sees each phone's own Tailscale address, so it correctly tells phones apart from the jukebox computer.

Do not put Tailscale and a reverse proxy (such as nginx or Caddy) in front of the jukebox unless the jukebox's `application.yml` also has `server.forward-headers-strategy: native`. Without that setting, requests through a proxy on the same computer appear to come from the jukebox computer itself, and Stream to Device refuses them.

## Part 3: Set up an Android phone or tablet

### Install and sign in

1. Install **Tailscale** from Google Play: https://play.google.com/store/apps/details?id=com.tailscale.ipn
2. Open it and tap **Get Started** (or **Sign in**). Sign in with the same account as the jukebox computer.
3. When Android asks to allow Tailscale to set up a VPN connection, tap **OK**.
4. Tailscale shows **Connected** and lists your devices, including the jukebox computer.

### Keep Tailscale always on

1. **Always-on VPN:**
   - Samsung phones: open **Settings**, then **Connections**, then **More connection settings**, then **VPN**.
   - Other Android phones: open **Settings**, then **Network & internet**, then **VPN**.
   - Tap the gear icon next to **Tailscale** and turn on **Always-on VPN**. Android then starts Tailscale when the phone starts and reconnects it on its own when switching between Wi-Fi and cellular, or after losing signal.
   - Leave **Block connections without VPN** off. If it is on, the phone has no internet at all whenever Tailscale is not connected.
2. **No battery restrictions:** open **Settings**, then **Apps**, then **Tailscale**, then **Battery**, and choose **Unrestricted**. On Samsung phones, also make sure Tailscale is not listed under **Sleeping apps** or **Deep sleeping apps** in the battery settings. Otherwise the phone may stop Tailscale to save power.
3. Optional, the same for the JukeANator app: set its battery use to **Unrestricted** too. The app plays as a media service and is normally allowed to run, but this removes any doubt.

## Part 4: Set up an iPhone or iPad

### Install and sign in

1. Install **Tailscale** from the App Store: https://apps.apple.com/app/tailscale/id1470499037
2. Open it, tap **Get Started** or **Log in**, and sign in with the same account as the jukebox computer.
3. When iOS asks to add VPN configurations, tap **Allow**, then confirm with Face ID, Touch ID or the passcode.
4. Turn Tailscale on. It shows **Connected** and lists the jukebox computer.

### Keep Tailscale always on

1. In the Tailscale app, open its settings (tap the account icon or the gear), then **VPN On Demand**.
2. Turn on **VPN On Demand**, and make sure it applies on **Wi-Fi** and on **cellular**. iOS then reconnects Tailscale by itself whenever the phone has a network, including after a restart.
3. iOS may also show a **Connect On Demand** switch for Tailscale under **Settings**, **General**, **VPN & Device Management**, **VPN**, after tapping the information button next to Tailscale. Make sure it is on.

The first time the JukeANator app connects to the jukebox, iOS may ask to allow it to find devices on the local network. Tap **Allow**; otherwise the app cannot reach the jukebox while the phone is on the home Wi-Fi.

## Part 5: Connect the JukeANator app to the jukebox

Do this once on each phone or tablet. Tailscale must be connected.

### First, test with a web browser

Turn off the phone's Wi-Fi, so it uses cellular data; this proves the connection works away from home. Then, in the phone's web browser, open the following address, using the jukebox computer's Tailscale address and port:

```
http://100.x.y.z:8095/app/
```

The jukebox's Web UI should load. If it does not, see "Troubleshooting" below before continuing.

### Then, set up the app

1. Open the JukeANator app.
2. Tap the account icon at the top of the home screen, then **Settings**.
3. Under **Private Server URL**, enter the jukebox's Tailscale address, port included, for example `http://100.x.y.z:8095`.
4. Tap **Test Connection**. It should report success.
5. Tap **Save**. The app restarts against the home jukebox. Changing servers signs you out, since accounts belong to each server.
6. Tap the account icon, then **Login**, and sign in with your account on the home jukebox.
7. Open **Settings** again. **Stream to Device** is now shown. Turn it on.
8. The song the jukebox is playing starts on the phone, in step with the jukebox. On Android, a media notification appears; on iPhone, the song appears on the lock screen.

Settings shows a warning that Add Funds will not work because the address does not use HTTPS. That is expected and is not a concern here: Tailscale already encrypts the connection, and a home jukebox with a Professional license does not need Add Funds.

Use this same address at home too. With Tailscale on, the phone reaches the jukebox directly over the home network, so there is nothing to change when leaving or arriving home.

## Using it in the car

- Set everything up and start Stream to Device before driving. Do not change settings while driving.
- The app keeps playing with the screen off and alongside navigation apps. Play and pause are on the lock screen, in the notification (Android), and on a car stereo's controls when the phone is connected over Bluetooth. Android Auto and CarPlay screens are not supported yet. Pausing silences only the phone; the jukebox keeps playing.
- Skip and previous are not available. The jukebox decides what plays next.
- A navigation announcement or a phone call pauses or lowers the music, as with any music app.
- In areas with weak or no signal, the phone plays what it has already downloaded of the song. If the connection drops, the app reloads the song at the jukebox's position shortly after the signal returns.

### Mobile data use

Each song is sent as its original file:
- an MP3 song uses about 5 to 10 MB;
- a FLAC song uses about 25 to 40 MB.

An hour of MP3 music uses roughly 100 to 200 MB, and an hour of FLAC several times more. Consider this on a limited mobile data plan.

## Adding other listeners

There are two ways to let other members of the household listen:

- **Same Tailscale account (simplest):** sign in to Tailscale on their phone with the same account as in Part 1, then follow Part 3 or Part 4, and Part 5.
- **Their own sign-in:** in the admin console, open **Users** and choose **Invite users**. They accept the invitation, sign in to Tailscale with their own Google, Microsoft or Apple account, and then follow Part 3 or Part 4, and Part 5.

Each listener also needs their own account on the home jukebox (Part 5, step 6).

To give someone outside the household access to the jukebox computer only, use **Share** in the jukebox computer's "..." menu in the admin console. They see only that one computer, not the rest of your devices.

## Things not to turn on

- **Tailscale Funnel:** it publishes a device to the whole internet. Stream to Device does not need it, and it would expose the jukebox to anyone.
- **Exit nodes:** not needed. An exit node sends all of the phone's internet traffic through another device; the jukebox is reachable without one.
- **Block connections without VPN** (Android): see Part 3.

## Troubleshooting

### The Web UI does not load at http://100.x.y.z:8095/app/

Check the following, in order:
1. **Tailscale on the phone:** open the Tailscale app; it must show **Connected**, and the jukebox computer must appear in the list without "offline" or "last seen" beside it.
2. **Tailscale on the jukebox computer:** the tray icon must show **Connected**. If the computer is shown as offline, check that it is on, awake and on the internet, and that **Run unattended** is on.
3. **The jukebox itself:** on the jukebox computer, open `http://localhost:8095/app/` in a browser. If that fails, the jukebox is not running, or it uses another port.
4. **Windows Firewall:** confirm the rule from Part 2 exists and uses the jukebox's port. In an administrator PowerShell, run the command below; it should list the rule with **Enabled: True**.
5. **Allow incoming connections:** must be on in the Tailscale tray menu on the jukebox computer.

```powershell
Get-NetFirewallRule -DisplayName "JukeANator over Tailscale" | Get-NetFirewallPortFilter
```

### Stream to Device is not shown in Settings

- **Private Server URL:** check that it is the home jukebox's Tailscale address. Stream to Device is never offered by the default jukeanator.com server.
- **License:** the home jukebox must have a Professional license.
- **Network:** close Settings and open it again after Tailscale connects; the app checks what the server offers when Settings opens.

### Settings says Stream to Device "has not been enabled on this jukebox"

The jukebox has a Professional license, but its administrator has not turned Stream to Device on. See "Turn on Stream to Device" in Part 2. The same note appears after **Test Connection** in Settings.

### "The maximum number of devices are already streaming from this jukebox"

As many devices as **Maximum concurrent streams** allows are already streaming. Turn Stream to Device off on one of them, or wait about 2 minutes after a device stopped without turning it off (for example, it lost its connection), then turn Stream to Device on again. The administrator can also raise the maximum.

### Settings says Stream to Device is "Not available here"

This appears only when the app runs on the jukebox computer itself. If it appears on a phone, a reverse proxy on the jukebox computer is probably hiding the phone's address; see "Check the jukebox's settings" in Part 2.

### The music stops after a while

- **Android:** check that Tailscale and the JukeANator app have **Unrestricted** battery use, and that Always-on VPN is on.
- **iPhone:** check that VPN On Demand is on.
- **Both:** in the JukeANator app, open **Settings**, expand **Stream log** under Stream to Device, and tap **Send Log to Server**. The log is saved on the jukebox computer in the `stream-logs` folder under the jukebox's data directory, where it can be reviewed.

### One song is silent on the phone, then the next song plays

If the stream log shows `ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED` for one song, again and again until the jukebox moves on, the phone could not read that song's file, although the jukebox plays it. The usual cause is an MP3 file whose ID3 tag (song name, artist, cover art) is damaged: the tag says it is shorter than it really is, so left-over tag data sits before the music. The jukebox's own player and many desktop players look past it; the phone's player does not.

The jukebox works around this itself: when it sends such a file to a phone, it starts at the first piece of music and leaves out the tag and the left-over data. Nothing needs to be done to the music files. If a song still fails, save its tags again with a tag editor (for example Mp3tag), which writes a correct tag.

### Everything worked, then stopped after about six months

The jukebox computer's Tailscale key expired. Sign in to Tailscale on the jukebox computer again, then follow "Disable key expiry" in Part 2 so it does not happen again.

## Jellyfin over Tailscale

Jellyfin is a free media server. When it runs on the jukebox computer, the same Tailscale connection reaches it away from home, so the whole music library can be browsed and played from the car, not only what the jukebox is playing. Jellyfin and the jukebox are independent: Jellyfin needs no JukeANator license, and Stream to Device needs no Jellyfin.

This section assumes Jellyfin is already installed on the jukebox computer, with its music library set up, and listening on its default port, `8096`. Parts 1 to 4 of this guide must be done first; the phones need nothing more from Tailscale.

### Allow the Jellyfin port through Windows Firewall

As in Part 2, add a rule that allows Jellyfin's port only from your Tailscale devices. In an administrator PowerShell, run:

```powershell
New-NetFirewallRule -DisplayName "Jellyfin over Tailscale" -Direction Inbound -Protocol TCP -LocalPort 8096 -RemoteAddress 100.64.0.0/10 -Action Allow
```

### Check Jellyfin's network settings

Jellyfin treats Tailscale addresses as remote connections, since they are not part of the home network's address range. Two settings matter:

1. In a browser on the jukebox computer, open `http://localhost:8096` and sign in as a Jellyfin administrator.
2. Open the **Dashboard** (the menu at the top left, then **Dashboard**), then **Networking**.
3. Make sure **Allow remote connections to this server** is on. If it is off, Jellyfin refuses every Tailscale connection.
4. Optional: add `100.64.0.0/10` to **LAN networks**. Jellyfin then treats your Tailscale devices as part of the home network, so the remote streaming limit in the next step does not apply to them. If **LAN networks** is empty, Jellyfin works out the home network by itself; in that case, also add the home network's range, for example `192.168.1.0/24`, so it is not left out.
5. Click **Save**, then restart Jellyfin from the Dashboard so the network changes take effect.

### Choose how much mobile data Jellyfin uses

Jellyfin can convert songs to a smaller format while streaming, which saves mobile data at the cost of some quality and some work for the jukebox computer:
- **On the server:** in the **Dashboard**, open **Playback**, then **Streaming**, and set **Internet streaming bitrate limit** if you want a limit for remote connections. This applies only to devices Jellyfin treats as remote (see step 4 above).
- **In the music app:** most Jellyfin music apps have their own setting for streaming quality on mobile data, which is usually the simpler place to set it.

Without conversion, songs are sent as their original files, using the same amounts of data as described in "Mobile data use" above.

### Install a Jellyfin app on the phone

Either of these keeps playing with the screen off and alongside navigation apps:
- **Jellyfin** (the official app, for music and video): Android from Google Play, https://play.google.com/store/apps/details?id=org.jellyfin.mobile ; iPhone and iPad from the App Store, search for **Jellyfin Mobile**.
- **Finamp** (a music-only app, with downloads for offline listening): Android from Google Play, https://play.google.com/store/apps/details?id=com.unicornsonlsd.finamp ; iPhone and iPad from the App Store, search for **Finamp**.

If a link does not open, search for the app's name in the store. Check that the publisher is Jellyfin (for Jellyfin) or the Finamp project (for Finamp).

### Connect the app to Jellyfin

1. Make sure Tailscale is connected on the phone.
2. Open the Jellyfin app (or Finamp) and choose to add a server.
3. Enter the jukebox computer's Tailscale address with Jellyfin's port, for example `http://100.x.y.z:8096`.
4. Sign in with your **Jellyfin** user name and password. Jellyfin accounts are separate from JukeANator accounts.
5. Test with the phone's Wi-Fi turned off, as in Part 5, by playing a song.

As with the jukebox, use this same address at home too: with Tailscale on, the phone reaches Jellyfin directly over the home network.

### Listening offline

On long drives through areas without signal, Finamp (and the official app, for music) can download albums or playlists to the phone in advance, over Wi-Fi. Downloaded songs play with no connection and use no mobile data. Stream to Device cannot do this, since it follows what the jukebox is playing live.

### Jellyfin troubleshooting

- **The app cannot find the server:** open `http://100.x.y.z:8096` in the phone's web browser. If that fails too, check the same items as for the jukebox in "Troubleshooting" above, using port 8096 and the "Jellyfin over Tailscale" firewall rule, then check **Allow remote connections to this server**.
- **The app finds the server but sign-in fails:** check the Jellyfin user name and password at `http://localhost:8096` on the jukebox computer. The JukeANator account does not work here.
- **Playback stutters on cellular:** lower the streaming quality in the app's settings, or set a bitrate limit on the server.

## Alternative: port forwarding with Caddy

Tailscale is the recommended approach, and everything above works without this section. Use this alternative only if Tailscale becomes a problem, for example:
- a device cannot run Tailscale, such as a car's built-in browser or a friend's phone;
- the phone must use another VPN, such as a work VPN, since a phone runs only one VPN at a time;
- a public web address is wanted, one that works with nothing installed on the phone.

### How it works

- **Caddy** is a small web server that runs on the jukebox computer. It receives secure HTTPS connections from the internet and passes them to the jukebox (port 8095) and Jellyfin (port 8096) inside the computer.
- **The router** forwards port 443 (HTTPS), and optionally port 80 (HTTP), to the jukebox computer. Ports 8095 and 8096 are never opened to the internet.
- **DuckDNS** gives the home a free name, such as `myjukebox.duckdns.org`, which follows the home's internet address when the internet provider changes it.
- **Let's Encrypt** certificates make the connection secure. Caddy obtains and renews them by itself. Before issuing one, Let's Encrypt connects back to the home to check that the name is really yours; it can do that through port 443 alone, or through port 80.

Port 80 is optional. Forwarding it gives Let's Encrypt a second way to check the name, and sends anyone who types an `http://` address to the `https://` one. The JukeANator and Jellyfin apps use the `https://` address directly, so they work without it.

### What to consider first

Unlike Tailscale, this makes the jukebox and Jellyfin reachable by anyone on the internet who finds the address. Their sign-in pages are then the only protection:
- use strong passwords for every JukeANator and Jellyfin account, administrators especially;
- keep Caddy, Jellyfin and the jukebox up to date;
- remove accounts that are no longer used.

The examples below use `myjukebox` as the DuckDNS name, AT&T Fiber as the internet provider, and `192.168.1.226` as the jukebox computer's home address. Replace them with your own.

### Step 1: Check that the home has a public address

Port forwarding only works when the router has a public internet address of its own. Some providers share one address among many customers, which makes port forwarding impossible. AT&T Fiber provides a public address, but it is worth checking:
1. Open the router's settings (for AT&T gateways, `http://192.168.1.254`) and find its broadband or WAN IP address. On AT&T gateways, it is under **Broadband**, **Status**.
2. On a computer at home, open https://www.whatismyip.com
3. If both addresses are the same, port forwarding will work. If they differ, and the router's address starts with `100.64` to `100.127`, or `10.`, the provider shares addresses; ask the provider for a public address, or stay with Tailscale.

### Step 2: Create a DuckDNS name

One DuckDNS name covers both the jukebox and Jellyfin. Every name beneath it points to the same home address, and Caddy tells the services apart by the first part of the name (Step 7). For example, with the DuckDNS name `myjukebox`:
- `jukebox.myjukebox.duckdns.org` reaches the jukebox (port 8095);
- `jellyfin.myjukebox.duckdns.org` reaches Jellyfin (port 8096).

The name `myjukebox` is only an example; choose any name, such as one for the household. Do not create a second DuckDNS name for Jellyfin.

1. Open https://www.duckdns.org and sign in with a Google, GitHub, Reddit or X account.
2. Under **domains**, enter the name and click **add domain**. DuckDNS fills in the home's current address.
3. Note the **token** shown at the top of the page. Keep it private: anyone with it can point your name elsewhere.

Wherever this guide shows `myjukebox`, use your own name instead.

### Step 3: Keep the DuckDNS name up to date

The internet provider may change the home's address at any time. A scheduled task on the jukebox computer tells DuckDNS the current address every 5 minutes, whether or not anyone is signed in to Windows.

In an administrator PowerShell, run the following, replacing `myjukebox` and `YOUR-TOKEN` with your own:

```powershell
$action = New-ScheduledTaskAction -Execute 'powershell.exe' -Argument '-NoProfile -WindowStyle Hidden -Command "Invoke-RestMethod ''https://www.duckdns.org/update?domains=myjukebox&token=YOUR-TOKEN''"'
$trigger = New-ScheduledTaskTrigger -Once -At (Get-Date) -RepetitionInterval (New-TimeSpan -Minutes 5)
Register-ScheduledTask -TaskName 'DuckDNS update' -Action $action -Trigger $trigger -User 'SYSTEM' -RunLevel Highest
```

To check it, open **Task Scheduler**, find **DuckDNS update**, and confirm that **Last Run Result** shows that the operation completed successfully.

### Step 4: Give the jukebox computer a fixed home address

The router must always forward to the same computer, so that computer's home address must not change. On AT&T gateways:
1. Open `http://192.168.1.254`. When asked, enter the **Device Access Code** printed on the gateway's label.
2. Open **Home Network**, then **IP Allocation**.
3. Find the jukebox computer, choose **Allocate**, pick a fixed address (for example `192.168.1.226`), and save.

On other routers, look for **DHCP reservation** or **static lease**.

### Step 5: Forward port 443, and optionally port 80

AT&T gateways set up a forward in two stages, on two different pages. The **Custom Services** page only defines a service (a name and a port); it has no field for a computer. The main **NAT/Gaming** page then assigns that service to a computer. Both ports go to Caddy, which passes each request on to the jukebox (8095) or Jellyfin (8096), so never forward 8095 or 8096 themselves.
1. Open **Firewall**, then **NAT/Gaming**. Enter the Device Access Code from the gateway's label if asked. This main page has a **Service** list, a **Needed by Device** list, an **Add** button, and a **Hosted Applications** table.
2. If **Hosted Applications** lists an old direct forward of 8095 or 8096 (for example a Jellyfin service), click **Remove** next to it. A service can only be deleted on the Custom Services page once it is no longer hosted; otherwise the gateway reports "You cannot remove an application while it is being hosted."
3. Click **Custom Services**. Under **Service Entry**, add a service named `Caddy HTTPS`: Global Port Range 443 to 443, Base Host Port 443, Protocol TCP/UDP. Click **Add**.
4. Optionally, add a service named `Caddy HTTP`: Global Port Range 80 to 80, Base Host Port 80, Protocol TCP. Click **Add**.
5. Click the **NAT/Gaming** tab to return to the main page. Under **Service**, choose **Caddy HTTPS**; under **Needed by Device**, choose the jukebox computer; click **Add**.
6. If you added **Caddy HTTP**, assign it the same way.
7. Check that **Hosted Applications** lists only these services, all for the jukebox computer, and nothing for 8095 or 8096.

When a service is added, the gateway may warn that "the change you are attempting to make may cause AT&T U-verse TV to stop working properly". The warning concerns only the set-top boxes of AT&T's former U-verse TV service, which used some of these ports. Without such a box (DIRECTV and streaming apps do not count), click **Confirm**. With one, click **Cancel** for port 80 and forward port 443 only.

On other routers, look for **Port Forwarding** or **Virtual Servers**, and forward TCP port 443 (and optionally port 80) to the jukebox computer's fixed address.

### Step 6: Allow Caddy's ports through Windows Firewall

In an administrator PowerShell, run the following. If port 80 is not forwarded, use `-LocalPort 443` instead.

```powershell
New-NetFirewallRule -DisplayName "Caddy HTTP and HTTPS" -Direction Inbound -Protocol TCP -LocalPort 80,443 -Action Allow
```

Do not open 8095 or 8096 to the internet; only Caddy reaches them, from inside the computer.

### Step 7: Install Caddy

1. Download Caddy for Windows (amd64) from https://caddyserver.com/download
2. Create the folder `C:\caddy`, and save the downloaded file in it as `caddy.exe`.
3. In `C:\caddy`, create a text file named `Caddyfile`, with no extension, containing the text below. Use your own DuckDNS name. Leave out the Jellyfin part if Jellyfin is not used.

```
jukebox.myjukebox.duckdns.org {
    reverse_proxy 127.0.0.1:8095
}

jellyfin.myjukebox.duckdns.org {
    reverse_proxy 127.0.0.1:8096
}
```

Test it once from an administrator PowerShell. Caddy prints its progress, including obtaining the certificates. When it reports that certificates were obtained, stop it with Ctrl+C.

```powershell
C:\caddy\caddy.exe run --config C:\caddy\Caddyfile
```

Then install Caddy as a Windows service that starts with Windows, and start it:

```powershell
sc.exe create caddy start= auto binPath= "C:\caddy\caddy.exe run --config C:\caddy\Caddyfile"
sc.exe start caddy
```

After changing the Caddyfile later, restart the service with `sc.exe stop caddy` followed by `sc.exe start caddy`.

### Step 8: Tell the jukebox it is behind Caddy

This step is required for Stream to Device. Without it, every connection through Caddy appears to come from the jukebox computer itself, and Settings on every phone shows that Stream to Device is "Not available here".

In the jukebox's external `application.yml`, make sure the `server` section contains both of these lines, then restart the jukebox:

```yaml
server:
  port: 8095
  forward-headers-strategy: native
```

### Step 9: Tell Jellyfin it is behind Caddy

In the Jellyfin **Dashboard**, open **Networking**, add `127.0.0.1` to **Known proxies**, and save. Jellyfin then records the real address of each phone instead of Caddy's. **Allow remote connections to this server** must stay on.

### Step 10: Connect the apps

With the phone's Wi-Fi turned off and Tailscale turned off:
1. In the phone's web browser, open `https://jukebox.myjukebox.duckdns.org/app/`. The jukebox's Web UI should load, with a padlock in the address bar.
2. In the JukeANator app, open **Settings**, set **Private Server URL** to `https://jukebox.myjukebox.duckdns.org`, tap **Test Connection**, then **Save**. Sign in again, then turn on **Stream to Device**.
3. In the Jellyfin app or Finamp, add the server `https://jellyfin.myjukebox.duckdns.org` and sign in.

Since the address uses HTTPS, Settings no longer warns about Add Funds.

### Using these addresses at home

Some routers cannot route a connection to their own public address back into the home network. If the HTTPS addresses work on cellular but not on the home Wi-Fi, either switch the Private Server URL to the home address while at home (changing it signs you out), or keep Tailscale on the phone for use at home. AT&T gateways usually handle this correctly.

### Switching between Tailscale and Caddy

Both can be set up at the same time; they do not interfere with each other. Switching only means changing the **Private Server URL** in the JukeANator app, and the server address in the Jellyfin app, then signing in again. To stop using Caddy, delete Caddy's port forwarding entries on the router, then stop and remove the service with `sc.exe stop caddy` followed by `sc.exe delete caddy`.

### Caddy troubleshooting

- **Caddy reports that it cannot obtain certificates:** check that port 443 (and port 80, if used) is forwarded and allowed through Windows Firewall, that `myjukebox.duckdns.org` shows the home's current address on the DuckDNS page, and that no other program on the jukebox computer uses port 80 or 443.
- **The address does not load on cellular:** open https://www.duckdns.org and compare the address shown with the router's broadband address (Step 1). If they differ, check the DuckDNS update task (Step 3).
- **Stream to Device shows "Not available here" on a phone:** Step 8 is missing, or the jukebox was not restarted afterwards.
- **To see Caddy's messages:** stop the service with `sc.exe stop caddy`, run Caddy in an administrator PowerShell as in Step 7, and read its output. Start the service again afterwards.

## Installing the jukebox on Linux Mint

This section installs a standalone home jukebox on a Linux Mint computer that is also used for other things, for example as a Jellyfin server. The full Linux guide, [LinuxConfig.md](../LinuxConfig.md), is written for a jukebox in a bar, which runs nothing else; a home jukebox needs only part of it. Each step below names the part of LinuxConfig.md that has the details.

The steps assume the jukebox runs as your own Linux account, from the folder `~/jukeanator`, with its settings in `~/kiosk/config` and its data in `~/kiosk/data`, as `go.sh` sets them.

Start from a new installation, not a copy of another jukebox's `application.yml`. A copy can carry over settings that do not belong on a home jukebox, such as slave mode, the master's address and its location API key.

### Install step 1: Install Java and VLC

```bash
sudo apt update
sudo apt install openjdk-25-jre vlc
java -version
vlc --version
```

`java -version` must report 21 or later, and `vlc --version` must report 3.x. Use the VLC package from the Mint repositories, not the Flatpak or Snap version, which the jukebox cannot use. If `openjdk-25-jre` is not found, install `openjdk-21-jre` instead. Details: "Prerequisite: Java 21 or later" and "Prerequisite: media player" in LinuxConfig.md.

### Install step 2: Copy the WAR

Create the folder and copy `jukeanator-engine-0.0.1-SNAPSHOT.war` into it, for example from a USB drive or a network share:

```bash
mkdir -p ~/jukeanator
cp /path/to/jukeanator-engine-0.0.1-SNAPSHOT.war ~/jukeanator/
```

### Install step 3: Set the environment variables

Set `JWT_SECRET`, `DISCOGS_CONSUMER_KEY` and `DISCOGS_CONSUMER_SECRET` in `~/.profile`, as described in "Install JukeANator", Step 2 of LinuxConfig.md, then sign out and back in. `JWT_SECRET` matters for Stream to Device: without it, every restart of the jukebox signs out every phone. (All three can instead be set once JukeANator is running, on the Admin screen under **Settings**, **Song Library** tab: fill in **Discogs consumer key** and **Discogs consumer secret**, press **Generate** next to **JWT secret**, then **Save** and restart. The Discogs values take effect right away; the JWT secret needs the restart.)

### Install step 4: Create go.sh

Create `~/jukeanator/go.sh` with the script in "Install JukeANator", Step 3 of LinuxConfig.md. Since Java is installed rather than bundled, delete its `export PATH=...` line. Then make it executable:

```bash
chmod +x ~/jukeanator/go.sh
```

If the script was copied from a Windows computer, also run `sed -i 's/\r$//' ~/jukeanator/go.sh`; otherwise bash fails with errors such as `$'\r': command not found`.

### Install step 5: First start

```bash
~/jukeanator/go.sh
```

On the first start the jukebox creates `~/kiosk/config/application.yml`, set up as a standalone jukebox, and opens its Settings screen. Then:
- Accept the license agreement.
- Register the computer with the email and passcode of a customer that has a **Professional** license. Stream to Device is offered only on a Professional jukebox.
- When asked to scan for songs, choose the music folder. It can be the same folder Jellyfin uses.

When it is running, choose **Exit** on the Admin screen, so the settings below can be changed.

### Install step 6: Change the settings for a home jukebox

Open `~/kiosk/config/application.yml` in a text editor, for example with `xed ~/kiosk/config/application.yml`, and change the following.

**The media player.** Nothing to do: the default, `winamp`, is for Windows only, so on Linux the jukebox changes it to `player-type: vlc` by itself at startup.

**The server section.** The jukebox needs `port` and `forward-headers-strategy` inside the existing `server:` section, as shown in the "Linux Mint checklist, start to finish" at the end of this guide. Do not add a second `server:` line. Turning on Stream to Device in the Settings screen writes `forward-headers-strategy` for you, and **Server port** sets `port`. Do not add `address: 127.0.0.1`: it stops every other computer, including phones on the home network, from reaching the jukebox. If the file already has it, turning on Stream to Device replaces it with `address: 0.0.0.0`.

**The jukebox window.** Under `user-interface:`, check that `always-on-top` is `false` (the default). With `true`, the jukebox window keeps other windows from appearing over it, which suits a bar but not a computer that is also used for other things.

**Email verification.** Nothing to do. On a jukebox in commercial mode, a new account cannot sign in until its owner opens a link sent by email. A home jukebox with a Professional license is not in commercial mode, and it normally cannot send email, so it skips that step whatever `email.verification-required` says: new accounts sign in at once, and an account still waiting for its link is activated the next time its owner signs in. The Recover Password link still needs email: to use it, set the `SMTP_HOST`, `SMTP_USERNAME` and `SMTP_PASSWORD` environment variables.

Save the file and start `go.sh` again. Then, on the computer, open `http://localhost:8095/app/`: the Web UI should load. Create an account there for each listener.

### Install step 7: Start the jukebox automatically

So the jukebox comes back after a restart or power cut:
- **Start go.sh at sign-in:** follow "Auto-Start JukeANator at Power-On", Step 3 in LinuxConfig.md, using `/home/YOUR-USER-NAME/jukeanator/go.sh` as the command.
- **Sign in automatically:** follow "Kiosk Mode Settings", Step 4 in LinuxConfig.md. Without it, the jukebox starts only after someone signs in.
- **Power on after a power cut:** optional, "Auto-Start JukeANator at Power-On", Step 1 in LinuxConfig.md.
- **Never sleep:** in **System Settings**, then **Power Management**, set **Suspend when inactive** to **Never**. Optionally, also follow "Kiosk Mode Settings", Step 3, which blocks sleep entirely.

The other parts of LinuxConfig.md (touchscreens, the remaining kiosk mode settings, and Wi-Fi at a location) are for a jukebox in a bar and are not needed here. Its "Network Security" section is replaced by the Caddy steps below.

## Alternative: Caddy on a Linux Mint jukebox computer

This section is for a jukebox computer that runs Linux Mint (or another Ubuntu or Debian based Linux) instead of Windows. Read "Alternative: port forwarding with Caddy" above first: how it works, what to consider first, and the router steps are the same. Only the steps on the jukebox computer itself differ.

The examples again use `myjukebox` as the DuckDNS name and `192.168.1.226` as the jukebox computer's home address.

### Linux step 1: Do the router and DuckDNS steps

Follow these steps from the Windows section, unchanged:
- Step 1: Check that the home has a public address.
- Step 2: Create a DuckDNS name.
- Step 4: Give the jukebox computer a fixed home address.
- Step 5: Forward port 443, and optionally port 80.

### Linux step 2: Keep the DuckDNS name up to date

A small script, run every 5 minutes by cron, tells DuckDNS the home's current address. In a terminal, run the following, replacing `myjukebox` and `YOUR-TOKEN` with your own:

```bash
mkdir -p ~/duckdns && cd ~/duckdns
cat > duck.sh <<'EOF'
#!/bin/sh
echo url="https://www.duckdns.org/update?domains=myjukebox&token=YOUR-TOKEN&ip=" | curl -sS -o "$HOME/duckdns/duck.log" -K -
EOF
chmod 700 duck.sh
./duck.sh && cat duck.log
```

The last command should print `OK`. Then add it to cron:

```bash
(crontab -l 2>/dev/null; echo "*/5 * * * * $HOME/duckdns/duck.sh >/dev/null 2>&1") | crontab -
```

The script passes the token to curl on its standard input, so it does not appear in the list of running programs.

### Linux step 3: Install Caddy

Install Caddy from its official package repository, so that it is updated with the rest of the system:

```bash
sudo apt install -y debian-keyring debian-archive-keyring apt-transport-https curl
curl -1sLf 'https://dl.cloudsmith.io/public/caddy/stable/gpg.key' | sudo gpg --dearmor -o /usr/share/keyrings/caddy-stable-archive-keyring.gpg
curl -1sLf 'https://dl.cloudsmith.io/public/caddy/stable/debian.deb.txt' | sudo tee /etc/apt/sources.list.d/caddy-stable.list
sudo chmod o+r /usr/share/keyrings/caddy-stable-archive-keyring.gpg /etc/apt/sources.list.d/caddy-stable.list
sudo apt update
sudo apt install caddy
```

The package installs Caddy as a systemd service, which starts with the computer. Its settings are in `/etc/caddy/Caddyfile`.

### Linux step 4: Allow Caddy's ports through the firewall

Do this before configuring Caddy in Linux step 5: Caddy cannot obtain its certificates while the firewall blocks port 443.

Linux Mint's firewall, ufw, is off unless it was turned on. Check it with `sudo ufw status`. If it reports `active`, allow Caddy's ports. Leave out the first line if port 80 is not forwarded on the router.

```bash
sudo ufw allow 80/tcp
sudo ufw allow 443/tcp
```

Do not allow 8095 or 8096 from the internet; away from home, only Caddy reaches them, from inside the computer.

With ufw active, the jukebox and Jellyfin are also blocked for devices on the home network, such as another computer or a TV, that connect to them directly at `http://192.168.1.x:8095` and `http://192.168.1.x:8096`. To allow them, using your home network's range:

```bash
sudo ufw allow from 192.168.1.0/24 to any port 8095 proto tcp
sudo ufw allow from 192.168.1.0/24 to any port 8096 proto tcp
```

When Stream to Device is turned on in the jukebox's Settings screen, the result screen shows the jukebox's own version of the first command, with its port and home network range.

### Linux step 5: Configure Caddy

Open the settings file with `sudo nano /etc/caddy/Caddyfile`, delete the sample it contains, and enter the text below. Use your own DuckDNS name. Leave out the Jellyfin part if Jellyfin is not used.

```
jukebox.myjukebox.duckdns.org {
    reverse_proxy 127.0.0.1:8095
}

jellyfin.myjukebox.duckdns.org {
    reverse_proxy 127.0.0.1:8096
}
```

Save the file (Ctrl+O, Enter, then Ctrl+X), then check it, apply it and watch Caddy's messages:

```bash
sudo caddy validate --config /etc/caddy/Caddyfile
sudo systemctl reload caddy
journalctl -u caddy -f
```

When the messages report that a certificate was obtained for each name, press Ctrl+C. Caddy keeps running as a service.

After changing the Caddyfile later, run `sudo systemctl reload caddy` again.

### Linux step 6: Tell the jukebox and Jellyfin they are behind Caddy

Follow Step 8 and Step 9 from the Windows section, unchanged. Step 8 is required for Stream to Device: without `server.forward-headers-strategy: native` in the jukebox's external `application.yml`, every connection through Caddy appears to come from the jukebox computer itself. Turning on Stream to Device in the jukebox's Settings screen adds this line by itself.

### Linux step 7: Keep the computer awake

Open **System Settings**, then **Power Management**. Set the options to suspend the computer to **Never** for when it is on AC power. Turning off the screen is fine.

### Linux step 8: Connect the apps

Follow Step 10 from the Windows section, unchanged. The section "Using these addresses at home" also applies.

### Caddy on Linux troubleshooting

- **To see Caddy's messages:** run `journalctl -u caddy -f`, or `journalctl -u caddy --since "1 hour ago"` for recent ones.
- **Caddy reports that it cannot obtain certificates:** check that port 443 (and port 80, if used) is forwarded and allowed through ufw, and that the DuckDNS page shows the home's current address. Check also that no other program uses port 80 or 443: `sudo ss -ltnp | grep -E ':(80|443) '` should list only Caddy.
- **The DuckDNS name shows an old address:** run `~/duckdns/duck.sh` and check that `~/duckdns/duck.log` contains `OK`. Check that `crontab -l` lists the script.
- **Stream to Device shows "Not available here" on a phone:** Step 8 of the Windows section is missing, or the jukebox was not restarted afterwards.
- **To stop using Caddy:** delete Caddy's port forwarding entries on the router, then run `sudo systemctl disable --now caddy`.

### Linux Mint checklist, start to finish

This checklist covers the whole setup on a Linux Mint jukebox computer that also runs Jellyfin, in order. The commands are given in the Linux steps above; each item names the step to use. Install the jukebox first, as described in "Installing the jukebox on Linux Mint" above.

Ports used:
- **8095:** the jukebox. Caddy connects to it; it also stays reachable directly on the home network.
- **8096:** Jellyfin. Caddy connects to it; it also stays reachable directly on the home network.
- **443, and optionally 80:** Caddy. These are the only ports forwarded on the router.

The jukebox needs two settings in the `server:` section of its external `application.yml`. Neither is there by default; without them, the jukebox listens on port 8080. The file already has a `server:` section, with compression settings. With both lines, it reads:

```yaml
server:
  port: 8095
  forward-headers-strategy: native
  compression:
    enabled: true
    mime-types: application/json,text/html,text/css,text/javascript,application/javascript
    min-response-size: 2KB
```

Do not add a second `server:` line to the file: the jukebox then fails to start, reporting a duplicate key.

- `port: 8095` sets the jukebox's port. Without it, the jukebox uses 8080. It can also be set in the Settings screen (**Server port**, shown once Stream to Device is on).
- `forward-headers-strategy: native` is required for Stream to Device through Caddy. Turning on Stream to Device in the Settings screen adds it.
- Do not add `address: 127.0.0.1`, from the "Network Security" section of LinuxConfig.md: that is for a jukebox in a bar, and it refuses every connection from another computer, including the home network's. If the file has it, turning on Stream to Device in the Settings screen replaces it with `address: 0.0.0.0` (every network connection). The router never forwards 8095, so the internet still reaches the jukebox only through Caddy.

#### A. Prepare the jukebox and Jellyfin

1. In the jukebox's Settings screen, turn on **Enable Stream to Device**, set **Maximum concurrent streams**, for example to 2, and set **Server port** to 8095. Save. The result screen lists the changes that need a restart and the firewall command for this computer.
2. Restart the jukebox, then open `http://localhost:8095/app/` on the jukebox computer. The Web UI should load. Check that the `server:` section of the external `application.yml` reads as shown above (with `address: 0.0.0.0` too, if the file had `address: 127.0.0.1`).
3. If ufw is active, allow the home network to reach the jukebox and Jellyfin: Linux step 4. Then open `http://192.168.1.x:8095/app/` on another computer at home, using the address `hostname -I` reports; it should load.
4. Open `http://localhost:8096` on the jukebox computer. Jellyfin should load.
5. In the Jellyfin **Dashboard**, open **Networking**. Turn on **Allow remote connections to this server**, add `127.0.0.1` to **Known proxies**, save, and restart Jellyfin.
6. Keep the computer awake: Linux step 7.
7. Run `hostname -I` in a terminal and write down the computer's home address, `192.168.1.x`.

#### B. Router

1. Check that the home has a public address: Step 1 of the Windows section. If it does not, stop here; use Tailscale instead.
2. Give the jukebox computer a fixed home address, the one from item A7: Step 4 of the Windows section.
3. Forward TCP port 443, and optionally port 80, to the jukebox computer: Step 5 of the Windows section. Do not forward 8095 or 8096.

#### C. DuckDNS

1. Create the DuckDNS name and copy the token: Step 2 of the Windows section.
2. Create the update script and schedule it: Linux step 2. The script must print `OK`, and `crontab -l` must list it.

#### D. Caddy

1. Install Caddy: Linux step 3.
2. Allow port 443, and port 80 if forwarded, if ufw is active: Linux step 4. Do this before item 4, or Caddy cannot obtain its certificates.
3. Write the Caddyfile, with the jukebox at `127.0.0.1:8095` and Jellyfin at `127.0.0.1:8096`: Linux step 5.
4. Validate and reload it, then watch the messages until a certificate is obtained for both names: Linux step 5.

#### E. Test from a phone, with Wi-Fi off

1. In the phone's web browser, open `https://jukebox.myjukebox.duckdns.org/app/`. The Web UI should load, with a padlock.
2. In the JukeANator app, open **Settings**, set **Private Server URL** to `https://jukebox.myjukebox.duckdns.org`, tap **Test Connection**, then **Save**. Sign in with your account on the home jukebox, then turn on **Stream to Device**.
3. In the Jellyfin app or Finamp, add the server `https://jellyfin.myjukebox.duckdns.org`, sign in with your Jellyfin account, and play something.
4. Turn the phone's Wi-Fi back on and check both addresses again. If they do not load at home, see "Using these addresses at home" in the Windows section; at home, `http://192.168.1.x:8095` always works.

#### F. Restart the computer and check again

1. Restart the jukebox computer.
2. Run `systemctl is-active caddy jellyfin`. Both should report `active`.
3. Open `http://localhost:8095/app/`. If the jukebox did not start by itself, set it to start automatically before relying on it away from home.
4. After 5 minutes, check that `~/duckdns/duck.log` still contains `OK`.
5. Repeat item E1 with the phone's Wi-Fi off.
