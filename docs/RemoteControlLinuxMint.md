For most people, the best choice is **RustDesk** for the full desktop, plus **SSH** for command-line work. RustDesk is free and open source, shows the real screen, and works on a LAN or over the internet without router changes.

**RustDesk (full desktop)**
1. On both PCs, go to the official RustDesk GitHub releases page and, in the **Ubuntu** column (not "Windows" or any other OS), click **Download** for your architecture — this is the `.deb` package; Linux Mint is Ubuntu-based so this is the right one. It will land in `~/Downloads` by default.
2. Install it from a terminal:

```bash
cd ~/Downloads
sudo dpkg -i rustdesk*.deb
sudo apt install -f
```

3. On the PC to be controlled, open RustDesk and note its ID. For access when nobody is there, set a permanent password under Settings, Security.
4. On the other PC, enter that ID, connect and type the password.

By default, RustDesk uses public servers to set up connections, and sometimes to relay the encrypted traffic. To stay entirely on your LAN, enable direct IP access in the Security settings and connect by IP address.

**SSH (terminal and file copying)**

On the PC to be controlled:

```bash
sudo apt install openssh-server
```

If its firewall is on:

```bash
sudo ufw allow ssh
```

From the other PC:

```bash
ssh username@192.168.1.50
```

You can also browse its files by entering `sftp://username@192.168.1.50` in the Mint file manager (press Ctrl+L for the address bar).

**Alternatives**
- **NoMachine:** very smooth, with good audio and video. It is free for personal use but not open source.
- **x11vnc with Remmina:** both are in Mint's repositories and need no outside service. It takes more setup, is slower, and should be tunneled through SSH.
- **xrdp with Remmina:** this normally opens a separate desktop session instead of showing what is on the screen, so it is a poor fit for watching or helping with a live screen.

**Common problems**
- **Session type:** use the default Cinnamon session (X11). Remote control is less reliable under the experimental Wayland session, especially for unattended access.
- **Sleep:** turn off automatic suspend on the controlled PC, or it will become unreachable.
- **No monitor attached:** you may get a black or low-resolution screen. An inexpensive HDMI dummy plug usually fixes that.
- **Internet access:** don't forward VNC or RDP ports on your router. Use RustDesk, or a VPN such as Tailscale.

If the controlled PC is a jukebox kiosk, I would install both: SSH for updates, logs and restarts, and RustDesk for seeing exactly what is on the screen.