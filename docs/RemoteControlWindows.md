For Windows 11, use **RustDesk** for the full desktop, plus **SSH** for command-line work. RustDesk is free and open source, shows the real screen, and works on a LAN or over the internet without router changes.

**RustDesk (full desktop)**
1. On both PCs, download the 64-bit (`x86_64`) `.exe` or `.msi` from the [official RustDesk releases page](https://github.com/rustdesk/rustdesk/releases) and run it.
2. On the PC to be controlled, choose the install option. This sets up the service needed for unattended access, administrator (UAC) prompts and the login screen.
3. On that same PC, open RustDesk and note its ID. For access when nobody is there, set a strong permanent password under Settings, Security.
4. On the other PC, enter that ID, connect and type the password.

By default, RustDesk uses public servers to set up connections, and sometimes to relay the encrypted traffic. To stay entirely on your LAN, enable direct IP access in the Security settings and connect by IP address (run `ipconfig` on the controlled PC to find it).

**SSH (terminal and file copying)**

On the PC to be controlled, open Terminal as administrator and run these one at a time:

```powershell
Add-WindowsCapability -Online -Name OpenSSH.Server~~~~0.0.1.0
```

```powershell
Set-Service -Name sshd -StartupType Automatic
```

```powershell
Start-Service sshd
```

Installing it normally adds the firewall rule for you. If connections are blocked, check that the network is set to Private in Settings, Network & internet.

From the other PC, replacing the username and address with your own:

```powershell
ssh username@192.168.1.50
```

Use the account's actual password, not the Windows Hello PIN. If you are unsure of the username, run `whoami` on the controlled PC and use the part after the backslash.

File Explorer cannot browse `sftp://` addresses. Use WinSCP, or copy files with `scp`:

```powershell
scp C:\temp\file.txt username@192.168.1.50:C:/temp/
```

**Alternatives**
- **Remote Desktop (RDP):** built in and very smooth on a LAN. The controlled PC needs Windows 11 Pro or higher, though any edition can connect to it. It locks the controlled PC's physical screen while you are connected, so it is a poor fit for watching or helping with a live screen.
- **Quick Assist:** built in and good for helping someone, but a person must be at the other PC to approve the session.
- **NoMachine:** smooth, with good audio and video. It is free for personal use but not open source.

**Common problems**
- **Sleep:** set sleep to Never under Settings, System, Power, or the PC will become unreachable.
- **UAC prompts:** if the screen freezes or you cannot click when one appears, RustDesk is probably running without being installed on the controlled PC.
- **No monitor attached:** you may get a black or low-resolution screen. An inexpensive HDMI dummy plug usually fixes that.
- **Security warnings:** SmartScreen or antivirus may flag RustDesk. This is generally a false alarm if the file came from the official page.
- **Internet access:** don't forward RDP, VNC or SSH ports on your router. Use RustDesk, or a VPN such as Tailscale.

If the controlled PC is a jukebox kiosk, I would install both: SSH for updates, logs and restarts, and RustDesk for seeing exactly what is on the screen. Avoid RDP there, since it would replace the jukebox display with the Windows lock screen.