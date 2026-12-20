# Linux Mint home server checklist: JukeANator and Jellyfin, at home and away

This checklist sets up Stream to Device on the Mint PC for computers and phones on the home Wi-Fi, and through Caddy for anywhere else (for example, Starbucks). It starts after the jukebox is installed; to install it, see "Installing the jukebox on Linux Mint" in [StreamToDeviceAwayFromHome.md](StreamToDeviceAwayFromHome.md). Replace `myjukebox` with your DuckDNS name everywhere it appears.

**Ports used**
- JukeANator: **8095**. Reached directly on the home network, and through Caddy from anywhere else.
- Jellyfin: **8096**. Reached directly on the home network, and through Caddy from anywhere else.
- Caddy: **443**, and optionally **80**. These are the only ports forwarded on the router. Never forward 8095 or 8096.

**What the jukebox now does by itself**
- On Linux, `player-type: winamp` is changed to `player-type: vlc` at startup, in `application.yml` too.
- With a Professional license (no commercial mode), new Web UI accounts sign in at once, with no verification email. An account still waiting for its email link is activated the next time its owner signs in.
- Turning on Stream to Device in the Settings screen writes `forward-headers-strategy: native`, replaces `address: 127.0.0.1` with `address: 0.0.0.0`, and shows the firewall command for this PC.

---

### A. Prepare the jukebox and Jellyfin on the Mint PC

- [ ] **1. Note the PC's home address.** Run `hostname -I` and write down the `192.168.1.x` address.
- [ ] **2. Run the latest jukebox build.** It must be a build from 2026-12-19 or later, which includes the automatic changes listed above. Copy the new WAR the same way as when installing.
- [ ] **3. Check the jukebox's server settings.** In the jukebox's external `application.yml` (`~/kiosk/config/application.yml`), the `server` section must not contain `address: 127.0.0.1`. That line refuses every connection from another computer, so delete it if it is there (step 4 also replaces it). Keep the compression lines already in the section. After step 4 and the restart in step 5, it reads:

```yaml
server:
  port: 8095
  address: 0.0.0.0
  forward-headers-strategy: native
  compression:
    enabled: true
    mime-types: application/json,text/html,text/css,text/javascript,application/javascript
    min-response-size: 2KB
```

  - `port: 8095` is your chosen port. Without it, the jukebox uses 8080.
  - `address: 0.0.0.0` (or no `address` line at all) accepts connections from the home network and from Caddy. The router does not forward 8095, so the internet still reaches the jukebox only through Caddy.
  - `forward-headers-strategy: native` is required for Stream to Device through Caddy.
  - Never add a second `server:` line: the jukebox then fails to start, reporting a duplicate key.
- [ ] **4. Turn on Stream to Device in the jukebox's Settings screen.**
  - Turn on **Enable Stream to Device**, set **Maximum concurrent streams** (for example, 2), and set **Server port** to 8095.
  - Save. If Stream to Device was already on, turn it off and save, then turn it on and save, so the result screen appears.
  - The result screen lists the changes that need a restart, and under "Also needed" the home address and the `ufw` command for this PC. Write down the command for step 6.
- [ ] **5. Restart the jukebox and check it.**
  - On the Mint PC, open `http://localhost:8095/app/` and confirm the Web UI loads.
  - Run `ss -ltnp | grep 8095`. It must show `0.0.0.0:8095` or `*:8095`, not `127.0.0.1:8095`.
  - In `application.yml`, `song-player:` should now say `player-type: vlc`.
- [ ] **6. Let the home network through the firewall.** Run `sudo ufw status`. If it says `active`, run the command from step 4, plus the same one for Jellyfin:

```bash
sudo ufw allow from 192.168.1.0/24 to any port 8095 proto tcp
sudo ufw allow from 192.168.1.0/24 to any port 8096 proto tcp
```

  If it says `inactive`, skip this.
- [ ] **7. Test from another computer at home.** On the Windows PC, open `http://192.168.1.x:8095/app/` with the address from step 1. The Web UI should load. Create an account for each listener; each one signs in at once, with no email. Sign in and turn on **Stream to Device**.
- [ ] **8. Check Jellyfin.** Open `http://localhost:8096` and confirm it loads.
- [ ] **9. Set Jellyfin's network options.** In the Jellyfin Dashboard, open **Networking**:
  - make sure **Allow remote connections to this server** is on;
  - add `127.0.0.1` to **Known proxies**;
  - save, then restart Jellyfin.
- [ ] **10. Keep the PC awake.** In **System Settings**, then **Power Management**, set suspend to **Never** on AC power.

### B. Router (AT&T gateway at `http://192.168.1.254`)

- [ ] **11. Confirm you have a public address.** Under **Broadband**, then **Status**, the IP address should match what https://www.whatismyip.com shows. If it doesn't, stop here: Caddy won't work, and Tailscale is the option.
- [ ] **12. Fix the PC's address.** Under **Home Network**, then **IP Allocation**, use **Allocate** to give the Mint PC the address from step 1, so it never changes.
- [ ] **13. Forward port 443, and optionally port 80, to the Mint PC.** The AT&T gateway does this in two stages: first you define a service (a name and a port) on the **Custom Services** page, then you assign it to a computer on the main **NAT/Gaming** page. Both ports go to Caddy, which then passes each request to the jukebox (8095) or Jellyfin (8096).
  - Why port 80 is optional: before issuing a certificate, Let's Encrypt connects back to check that the DuckDNS name is yours, and it can do that through port 443 alone. Port 80 adds a second way to check, and sends typed `http://` addresses to `https://`. The apps use `https://` directly, so they work without it.
  - Open **Firewall**, then **NAT/Gaming**. Enter the Device Access Code from the gateway's label if asked.
  - Remove any old direct forward of 8095 or 8096. If **Hosted Applications** lists one (for example a Jellyfin service on 8096), click **Remove** there first; only then can its service be deleted on the **Custom Services** page. Otherwise the gateway reports "You cannot remove an application while it is being hosted."
  - Click **Custom Services**. Under **Service Entry**, add a service named `Caddy HTTPS`: Global Port Range **443** to **443**, Base Host Port **443**, Protocol **TCP/UDP**. Click **Add**.
  - Optionally, add a second service named `Caddy HTTP`: Global Port Range **80** to **80**, Base Host Port **80**, Protocol **TCP**. Click **Add**.
  - Click the **NAT/Gaming** tab (the highlighted tab above the Custom Services list) to return to the main page; the Custom Services page has no field for a computer. Choose **Caddy HTTPS** under **Service** and the Mint PC under **Needed by Device**, then click **Add**. If you added **Caddy HTTP**, assign it the same way.
  - If the gateway warns that the change "may cause AT&T U-verse TV to stop working properly", click **Confirm** unless the house has an AT&T U-verse TV set-top box (DIRECTV and streaming apps do not count). With such a box, click **Cancel** for port 80 and forward port 443 only.
  - Check that **Hosted Applications** now lists only these services, all for the Mint PC, and nothing for 8095 or 8096.

### C. DuckDNS

- [ ] **14. Create the name.** Sign in at https://www.duckdns.org, add one domain, and copy your token. `myjukebox` is only an example; choose any name. One name covers both services: `jukebox.NAME.duckdns.org` reaches the jukebox and `jellyfin.NAME.duckdns.org` reaches Jellyfin, and Caddy tells them apart (step 19). Do not create a second name for Jellyfin.
- [ ] **15. Create the updater script.** Replace `YOUR-TOKEN` with your token:

```bash
mkdir -p ~/duckdns && cd ~/duckdns
cat > duck.sh <<'EOF'
#!/bin/sh
echo url="https://www.duckdns.org/update?domains=myjukebox&token=YOUR-TOKEN&ip=" | curl -sS -o "$HOME/duckdns/duck.log" -K -
EOF
chmod 700 duck.sh
./duck.sh && cat duck.log
```

  It must print `OK`.
- [ ] **16. Schedule it every 5 minutes:**

```bash
(crontab -l 2>/dev/null; echo "*/5 * * * * $HOME/duckdns/duck.sh >/dev/null 2>&1") | crontab -
```

  Run `crontab -l` to confirm the line is there.

### D. Caddy

- [ ] **17. Install Caddy:**

```bash
sudo apt install -y debian-keyring debian-archive-keyring apt-transport-https curl
curl -1sLf 'https://dl.cloudsmith.io/public/caddy/stable/gpg.key' | sudo gpg --dearmor -o /usr/share/keyrings/caddy-stable-archive-keyring.gpg
curl -1sLf 'https://dl.cloudsmith.io/public/caddy/stable/debian.deb.txt' | sudo tee /etc/apt/sources.list.d/caddy-stable.list
sudo chmod o+r /usr/share/keyrings/caddy-stable-archive-keyring.gpg /etc/apt/sources.list.d/caddy-stable.list
sudo apt update
sudo apt install caddy
```

- [ ] **18. Open Caddy's ports in the firewall.** Do this before step 20: Caddy cannot obtain its certificates while the firewall blocks port 443. Run `sudo ufw status`. If it says `active`, run `sudo ufw allow 443/tcp`, and also `sudo ufw allow 80/tcp` if port 80 was forwarded in step 13. If it says `inactive`, skip this. Do not allow 8095 or 8096 from everywhere; step 6 allows them from the home network only.
- [ ] **19. Write the Caddyfile.** Run `sudo nano /etc/caddy/Caddyfile`, delete everything in it, and enter:

```
jukebox.myjukebox.duckdns.org {
    reverse_proxy 127.0.0.1:8095
}

jellyfin.myjukebox.duckdns.org {
    reverse_proxy 127.0.0.1:8096
}
```

  Save with Ctrl+O, Enter, then Ctrl+X.
- [ ] **20. Check and apply it:**

```bash
sudo caddy validate --config /etc/caddy/Caddyfile
sudo systemctl reload caddy
journalctl -u caddy -f
```

  Wait for a "certificate obtained successfully" message for both names, then press Ctrl+C.

### E. Test from your phone, with Wi-Fi off

- [ ] **21. Browser test.** Open `https://jukebox.myjukebox.duckdns.org/app/`. The Web UI should load with a padlock.
- [ ] **22. JukeANator app:**
  - In **Settings**, set **Private Server URL** to `https://jukebox.myjukebox.duckdns.org`.
  - Tap **Test Connection**, then **Save**.
  - Sign in with your account on Tom's Jukebox.
  - Turn on **Stream to Device**.
- [ ] **23. Jellyfin or Finamp app.** Add the server `https://jellyfin.myjukebox.duckdns.org`, sign in with your Jellyfin account, and play something.
- [ ] **24. Home Wi-Fi test.** Turn Wi-Fi back on and check both DuckDNS addresses again. If they don't load, the gateway isn't routing its own public address back inside your network. At home, use the direct addresses instead: `http://192.168.1.x:8095` for the jukebox and `http://192.168.1.x:8096` for Jellyfin.

### F. Final check: restart the PC

- [ ] **25. Restart and confirm everything comes back on its own:**
  - Run `systemctl is-active caddy jellyfin`. Both should say `active`.
  - The jukebox should be running, and `http://localhost:8095/app/` should load. If it didn't start by itself, it needs to be set up to start automatically before you rely on this away from home.
  - On the Windows PC, `http://192.168.1.x:8095/app/` should load.
  - Wait 5 minutes, then confirm `~/duckdns/duck.log` still says `OK`.
  - Repeat step 21 on cellular.

Once step 25 passes, you're ready for Starbucks.
