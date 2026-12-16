# Stream to Device Away from Home with Tailscale

This guide explains how to listen to a home jukebox from anywhere, for example in the car, using **Stream to Device** and **Tailscale**.

## What this guide covers

Stream to Device plays the song the jukebox is playing on a phone or tablet, in step with the jukebox. At home, the phone reaches the jukebox over the home Wi-Fi. Away from home, the phone needs a path back to the jukebox computer across the internet.

**Tailscale** provides that path. It is a private network for your own devices:
- Your phone and the jukebox computer join the same private network.
- Each device gets its own fixed address, of the form `100.x.y.z`, which works at home, on cellular data and on any other Wi-Fi network.
- Nothing is opened on your internet router, and the jukebox is never visible to the public internet.
- All traffic between your devices is encrypted.

Tailscale is the recommended approach. If it becomes a problem, the section "Alternative: port forwarding with Caddy" at the end of this guide describes another approach, which makes the jukebox reachable from the internet at an HTTPS address.

## Requirements

- **A standalone jukebox in the home** with a **Professional (non-commercial) license**. Stream to Device is offered only on a Professional jukebox. It is never offered by the jukeanator.com server, and never on the jukebox computer itself, which already plays the music.
- **Stream to Device turned on by the jukebox's administrator.** It is off by default, since every stream uses the home's upload bandwidth. See "Turn on Stream to Device" in Part 2.
- **The jukebox computer stays on**, connected to the internet, and does not go to sleep.
- **The JukeANator app** on each phone or tablet: Android from Google Play, or iPhone and iPad from the App Store. The app keeps playing with the screen off or while you use other apps (such as navigation). A web browser can also be used, but a browser may stop the music when the page is in the background, so the app is recommended in the car.
- **A JukeANator account on the home jukebox** for each listener. Accounts belong to each server, so an account on jukeanator.com does not sign in to the home jukebox. Stream to Device requires signing in.
- **A Tailscale account.** The free Personal plan is enough for a household.
- **The jukebox's port number.** This guide uses `8095` as the example. The port is set by `server.port` in the jukebox's external `application.yml`; use your own port wherever this guide shows `8095`.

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
- **The router** forwards ports 443 (HTTPS) and 80 (HTTP) to the jukebox computer. Ports 8095 and 8096 are never opened to the internet.
- **DuckDNS** gives the home a free name, such as `myjukebox.duckdns.org`, which follows the home's internet address when the internet provider changes it.
- **Let's Encrypt** certificates make the connection secure. Caddy obtains and renews them by itself; it needs port 80 for that.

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

1. Open https://www.duckdns.org and sign in with a Google, GitHub, Reddit or X account.
2. Under **domains**, enter a name, for example `myjukebox`, and click **add domain**. DuckDNS fills in the home's current address.
3. Note the **token** shown at the top of the page. Keep it private: anyone with it can point your name elsewhere.

Any name beneath yours, such as `jukebox.myjukebox.duckdns.org` and `jellyfin.myjukebox.duckdns.org`, points to the same address. This guide uses one for each service.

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

### Step 5: Forward ports 443 and 80

On AT&T gateways:
1. Open **Firewall**, then **NAT/Gaming**. Enter the Device Access Code if asked.
2. Click **Custom Services**.
3. Add a service named `HTTPS`: global port range 443 to 443, protocol TCP, base host port 443. Click **Add**.
4. Add a service named `HTTP`: global port range 80 to 80, protocol TCP, base host port 80. Click **Add**.
5. Go back to **NAT/Gaming**. Under **Service**, choose **HTTPS**; under **Needed by Device**, choose the jukebox computer; click **Add**.
6. Do the same for **HTTP**.

On other routers, look for **Port Forwarding** or **Virtual Servers**, and forward TCP ports 443 and 80 to the jukebox computer's fixed address.

### Step 6: Allow ports 443 and 80 through Windows Firewall

In an administrator PowerShell, run:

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
    reverse_proxy localhost:8095
}

jellyfin.myjukebox.duckdns.org {
    reverse_proxy localhost:8096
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

Both can be set up at the same time; they do not interfere with each other. Switching only means changing the **Private Server URL** in the JukeANator app, and the server address in the Jellyfin app, then signing in again. To stop using Caddy, delete the two port forwarding entries on the router, then stop and remove the service with `sc.exe stop caddy` followed by `sc.exe delete caddy`.

### Caddy troubleshooting

- **Caddy reports that it cannot obtain certificates:** check that port 80 is forwarded and allowed through Windows Firewall, that `myjukebox.duckdns.org` shows the home's current address on the DuckDNS page, and that no other program on the jukebox computer uses port 80 or 443.
- **The address does not load on cellular:** open https://www.duckdns.org and compare the address shown with the router's broadband address (Step 1). If they differ, check the DuckDNS update task (Step 3).
- **Stream to Device shows "Not available here" on a phone:** Step 8 is missing, or the jukebox was not restarted afterwards.
- **To see Caddy's messages:** stop the service with `sc.exe stop caddy`, run Caddy in an administrator PowerShell as in Step 7, and read its output. Start the service again afterwards.
