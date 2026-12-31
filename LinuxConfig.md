# Linux Configuration

This guide sets up a Linux Mint PC to run JukeANator as a standalone or slave jukebox. For a Windows PC, see [WindowsConfig.md](WindowsConfig.md). For master mode and the optional MySQL database, see [MasterConfig.md](MasterConfig.md). For building from source and running the tests, see [README.md](README.md).

The sections below are in the order they are normally done:

1. Prerequisite: Java 21 or later
2. Prerequisite: media player
3. Install JukeANator
4. ELO ET2002L touchscreen (only if this touchscreen is used)
5. eGalax touchscreen (only if this touchscreen is used, for example in a converted TouchTunes Maestro)
6. Kiosk Mode Settings
7. Auto-Start JukeANator at Power-On
8. Network Security (before connecting to a location's Wi-Fi)

## Prerequisite: Java 21 or later

The application needs a **Java 21 or later** runtime (64-bit). The instructions below install the distribution's OpenJDK 25 package (the current long-term support release); OpenJDK 21 works the same way. A full JRE is needed, not a "headless" one, because the kiosk UI uses Swing.

There are two ways to provide Java:

- **Installed Java (described below):** install Java 21 or later once and make it the default. Then remove the `export PATH="$PWD/jdk-25.0.2/bin:$PATH"` line from `go.sh` (see "Install JukeANator").
- **Bundled JDK:** unzip a JDK 25 (the Eclipse Temurin `.tar.gz` for Linux x64, from https://adoptium.net/temurin/releases/?version=25) next to the WAR and keep that line in `go.sh`. The archive unpacks to a versioned folder such as `jdk-25.0.2+10`; rename it to `jdk-25.0.2`, or change the folder name in the script to match. Nothing has to be installed or made the default.

### Step 1: Install

Install OpenJDK 25 from the Mint repositories (`openjdk-25-jre` is the full JRE; do not use `openjdk-25-jre-headless` on its own):

```
sudo apt update
sudo apt install openjdk-25-jre
```

If `apt` reports that the package cannot be found (older Mint releases may not include Java 25), install `openjdk-21-jre` instead, or use the bundled JDK described above.

### Step 2: Make it the default and verify

```
java -version
```

`java -version` must report version 21 or later. If it reports an older version, choose Java 21 or later from the list this command shows (type its number and press Enter):

```
sudo update-alternatives --config java
```

Then run `java -version` again.

## Prerequisite: media player

The application needs a media player installed before it can play songs. It is chosen with `song-player.player-type` in the external `application.yml`. On Linux the player is VLC media player (`vlc`): the application drives VLC through its libraries (vlcj), so VLC 3.x must be installed with the same bitness as the JDK (64-bit). `detached-vlc` (a name carried over from older installs) behaves exactly like `vlc`.

The bundled default is `winamp`, which is Windows only. On Linux the application changes `player-type: winamp` to `player-type: vlc` by itself at startup, in the external `application.yml` too, so VLC must be installed.

Install VLC from the Mint repositories (not the Flatpak or Snap version: those are sandboxed and their libraries cannot be loaded by the application):

```
sudo apt update
sudo apt install vlc
```

Check it with `vlc --version` (it should report 3.x). After the first start, the `song-player:` section of `application.yml` reads:

```
song-player:
  player-type: vlc
```

`video-vlc` can be chosen instead in the Settings screen; it is never changed. It also plays music videos and karaoke (Professional license), see [Videos and Karaoke](docs/VideoKaraoke.md).

## Optional: CD drive for Rip CD

The Admin panel's Rip CD button reads the CD drive directly, so the account that runs JukeANator must be in the `cdrom` group. The first account created by the Linux Mint installer already is. To check, and add the account if `cdrom` is not listed:

```bash
groups
sudo usermod -aG cdrom "$USER"
```

Sign out and back in for the change to take effect. A USB CD drive needs no other setup. See `docs/CdRipper.md`.

## Install JukeANator

### Step 1: Get the WAR

Copy `jukeanator-engine-0.0.1-SNAPSHOT.war` to the directory the application will run from (for example `/home/kiosk/jukeanator`). To build it from source, run this in the project directory (no separate Maven install is needed; see [README.md](README.md) for details):

```
./mvnw clean package -DskipTests
```

This creates `target/jukeanator-engine-0.0.1-SNAPSHOT.war`.

### Step 2: Set the environment variables (once)

Keys and secrets are never put in the launch script. Set them once as permanent environment variables for the account that runs the application, so copies of the script can be shared without exposing them.

Standalone and slave installs need these variables (master mode needs more; see [MasterConfig.md](MasterConfig.md)):

- `DISCOGS_CONSUMER_KEY`: Discogs API consumer key (song metadata / internet search)
- `DISCOGS_CONSUMER_SECRET`: Discogs API consumer secret
- `JWT_SECRET`: signing key for web login tokens, 32+ random characters (see "Generate a JWT secret" below). If unset, the app still runs but web logins do not survive a restart

A variable only takes effect if the external `application.yml` (in `--app.config-dir`) keeps that property in its `${VARIABLE:default}` form. A literal value written there overrides it.

The Discogs key and secret can also be entered on the kiosk itself, once the application is running: on the Admin screen, press **Settings**, open the **Song Library** tab, fill in **Discogs consumer key** and **Discogs consumer secret**, and press **Save**. They take effect right away, with no restart. The values are written to the external `application.yml` as literals, so they override `DISCOGS_CONSUMER_KEY` and `DISCOGS_CONSUMER_SECRET`.

**Generate a JWT secret.**

```
openssl rand -base64 48
```

It prints a random 64-character value to use as `JWT_SECRET`.

Instead of the environment variable, the JWT secret can also be set on the kiosk itself, once the application is running: on the Admin screen, press **Settings**, open the **Song Library** tab, press **Generate** next to **JWT secret**, then **Save** and restart JukeANator. The value is written to the external `application.yml` as a literal, so it overrides `JWT_SECRET`. Master and slave jukeboxes must use the same value.

Open `~/.profile` in a text editor (`nano ~/.profile`) and add at the end:

```
# JukeANator
export DISCOGS_CONSUMER_KEY="INSERT_VALUE_HERE"
export DISCOGS_CONSUMER_SECRET="INSERT_VALUE_HERE"
export JWT_SECRET="INSERT_VALUE_HERE"
```

Then run `chmod 600 ~/.profile` so other accounts cannot read it, and log out and back in. Check one in a new terminal with `echo "$JWT_SECRET"`. (Use an editor rather than `echo ... >> ~/.profile`, which leaves the secret in the shell history. If the app runs as a systemd service, put the same lines without `export` in a `chmod 600` file and reference it with `EnvironmentFile=` in the unit.)

### Step 3: Create go.sh

Create `go.sh` in the same directory as the WAR and the `jdk-25.0.2` folder:

```
#!/usr/bin/env bash
# One-time step to make this script executable:  chmod +x go.sh
# Then launch it with:                           ./go.sh

# Run from the directory containing this script (and the WAR / JDK)
cd "$(dirname "$0")"

export PATH="$PWD/jdk-25.0.2/bin:$PATH"
WAR=jukeanator-engine-0.0.1-SNAPSHOT.war
mkdir -p logs

# Installs the build the nightly update check downloaded to updates/, saving the current WAR in archive/ first
install_update() {
  local archived="" stamp n
  if [ -f "$WAR" ]; then
    mkdir -p archive
    stamp=$(date -r "$WAR" +%Y%m%d)
    archived="archive/$WAR.$stamp"
    n=1
    while [ -e "$archived" ]; do
      n=$((n + 1))
      archived="archive/$WAR.${stamp}_$n"
    done
    if ! cp -p "$WAR" "$archived"; then
      echo "$(date '+%F %T') Could not save $WAR as $archived, so the update was not installed" >> logs/updates.log
      return
    fi
  fi
  if ! cp -p "updates/$WAR" "$WAR"; then
    [ -n "$archived" ] && cp -p "$archived" "$WAR"
    echo "$(date '+%F %T') Could not install updates/$WAR, so the previous build was kept" >> logs/updates.log
    return
  fi
  rm -f "updates/$WAR"
  echo "$(date '+%F %T') Installed updates/$WAR; the previous build is saved as $archived" >> logs/updates.log
}

# Stop restarting once the session is ending (sign-out, shutdown, Ctrl+C)
stopping=0
trap 'stopping=1' HUP INT TERM

while true; do
  [ -f "updates/$WAR" ] && install_update
  java --enable-native-access=ALL-UNNAMED -Dfile.encoding=UTF-8 -XX:+ExitOnOutOfMemoryError -XX:ErrorFile=logs/hs_err_pid%p.log -jar "$WAR" --app.config-dir="$HOME/kiosk/config" --app.data-dir="$HOME/kiosk/data"
  code=$?
  if [ "$code" -eq 0 ] || [ "$stopping" -eq 1 ]; then
    exit "$code"
  fi
  echo "$(date '+%F %T') JukeANator exited with code $code, restarting in 10 seconds" >> logs/restarts.log
  sleep 10
done
```

Then make it executable with `chmod +x go.sh`. Remove the `export PATH=...` line if Java is installed rather than bundled (see "Prerequisite: Java 21 or later"). If the WAR has a different file name, change it on the `WAR=` line.

Before each start, the script installs a newer build if the nightly update check has downloaded one (`install_update`; see "Automatic Updates" below).

The script restarts JukeANator if it stops unexpectedly:

- **Exit code 0 ends the script.** JukeANator exits with code 0 only when it is meant to stop: **Exit** on the Admin screen, a declined license agreement, the Free/Trial play limit, or a cancelled first-time music scan.
- **Any other exit code restarts it after 10 seconds.** This covers a crash, the Java process being killed (for example with `kill` or the System Monitor), and running out of memory. `-XX:+ExitOnOutOfMemoryError` makes Java exit when it runs out of memory, instead of carrying on with parts of the application no longer working. Each restart is recorded in `logs/restarts.log`.
- **Crash reports go to `logs/hs_err_pid*.log`.** If Java itself crashes, it writes the report there (`-XX:ErrorFile`); `%p` becomes the process id.
- **Signing out, shutting down or restarting, or pressing Ctrl+C in its terminal, ends the script too.** The `trap` line notices the signal the session sends, so the script stops instead of restarting JukeANator. Nothing restarts it until the next sign-in starts `go.sh` again (see "Auto-Start JukeANator at Power-On").

On first run the application seeds `~/kiosk/config/application.yml` (with `app.data-dir` pre-set to `~/kiosk/data`) if it does not already exist, then loads its settings from it. That is the external `application.yml` referred to throughout this guide.

Note the argument order: JVM options (`-D...`, `--enable-native-access=...`) come *before* `-jar <file>`, and everything after the jar filename is passed to the application. Putting `--app.config-dir` before `-jar` makes the Java launcher reject it as an unrecognized option.

### Optional: MySQL database

By default the application stores its data as files under `--app.data-dir`. To store it in MySQL instead, see [MasterConfig.md](MasterConfig.md).

## Automatic Updates

Standalone and slave jukeboxes keep themselves up to date:

- **Every night at 3:00 AM** the application compares its WAR with the one published on the JukeANator website (by SHA-256 checksum). If the published build is different, it downloads it to the `updates` folder next to the WAR, checks the download against the checksum, and logs `A new JukeANator build was downloaded` in `logs/jukeanator-service.log`. The `updates` folder holds at most one file: the build waiting to be installed. Nothing changes while JukeANator is running.
- **The next time `go.sh` starts JukeANator** (a restart of the PC, **Exit** and a new start, or a restart after a crash), it first copies the current WAR to the `archive` folder as `jukeanator-engine-0.0.1-SNAPSHOT.war.YYYYMMDD`, then copies the new build over the WAR and deletes it from `updates`. The date is the day that build was published (for a WAR copied in by hand, the day it was copied); a second archive for the same date gets `_2`, `_3` and so on. Each installation is recorded in `logs/updates.log`.
- **Older builds stay in `archive`.** Nothing deletes them; remove old ones by hand when no longer needed.

With the WAR in `/home/kiosk/jukeanator` (the paths below assume this), the folder then looks like this:

- `go.sh` and `jukeanator-engine-0.0.1-SNAPSHOT.war`
- `updates/jukeanator-engine-0.0.1-SNAPSHOT.war` (only while an update is waiting)
- `archive/jukeanator-engine-0.0.1-SNAPSHOT.war.20261209` (previous builds)
- `logs`

### Settings

In the external `application.yml`:

```
auto-update:
  enabled: true        # false = no nightly check and no downloads
  check-hour: 3        # local hour of the nightly check (0-23)
  time-zone: ~         # zone for check-hour; blank = the PC's time zone
  download-url: ~      # blank = app.master-instance-url + /temp/jukeanator-engine-0.0.1-SNAPSHOT.war
```

The check is skipped when `app.master-instance-url` and `download-url` are both blank, and when JukeANator is not started from a WAR (for example from an IDE). A change to these settings takes effect at the next start.

### Rolling back a bad build

If a new build does not work, put the previous one back:

1. Choose **Exit** on the Admin screen (or press Ctrl+C in the `go.sh` terminal).
2. In `/home/kiosk/jukeanator/archive`, find the build that worked (usually the newest file) and copy it over `/home/kiosk/jukeanator/jukeanator-engine-0.0.1-SNAPSHOT.war`, keeping the WAR's file name.
3. Delete any file in `/home/kiosk/jukeanator/updates`.
4. In `~/kiosk/config/application.yml`, set `enabled: false` under `auto-update:` (add the section if it is missing). Without this, the next nightly check downloads the bad build again and the next start installs it.
5. Start `go.sh` again.

Once a fixed build has been published, set `enabled: true` again and restart JukeANator.

In a terminal, steps 2 and 3 for an archive dated 2026-12-09 are:

```
cd /home/kiosk/jukeanator
cp -p archive/jukeanator-engine-0.0.1-SNAPSHOT.war.20261209 jukeanator-engine-0.0.1-SNAPSHOT.war
rm -f updates/*
```

### Updating an existing go.sh

A `go.sh` created before automatic updates existed still downloads updates (the application does that), but never installs them. Replace its contents with the script under "Step 3: Create go.sh", keeping its own `--app.config-dir` and `--app.data-dir` values. This is needed only once.

## ELO ET2002L touchscreen

The ET2002L is a 20" Elo desktop touch monitor. Its touch controller connects to the PC with either a **USB** cable or a **serial** (RS-232, 9-pin) cable; dual-interface controllers switch to USB only when a USB cable is plugged in. Connect only one of the two.

- **USB:** the screen appears as a standard HID touch device. No Elo driver is needed.
- **Serial:** the operating system cannot detect it by itself. Either the built-in kernel driver (recommended below) or the Elo Linux serial driver is used.

Connect the monitor's video cable as well, and make the touchscreen the primary display if the PC has more than one.

These steps assume the default Cinnamon desktop on X11. Install the tools used below once:

```
sudo apt update
sudo apt install xinput xinput-calibrator xserver-xorg-input-evdev evtest
```

### Step 1: Connect the touch controller

**USB:** plug in the USB cable. Tapping the screen should already move the mouse pointer; no driver and no `inputattach` are needed. To confirm that the kernel found the controller (Elo's USB vendor id is `04e7`), run:

```
lsusb | grep -i 04e7
```

Then skip to Step 2.

**Serial:** Linux Mint already includes a kernel driver for Elo serial controllers (the `elo` module), so nothing has to be downloaded. The kernel does not attach it to the serial port by itself, however: the `inputattach` utility does that, and a systemd service runs it at every boot. Current PCs have no serial (RS-232) port, so the serial cable is plugged into an RS-232 to USB adapter, and the adapter into a USB port on the PC.

*Find the serial port.* Plug in the adapter and list the serial ports the kernel found:

```
sudo dmesg | grep -i tty
```

The adapter shows up as `/dev/ttyUSB0` (or `/dev/ttyUSB1` and so on if more than one adapter is connected). The commands below use `/dev/ttyUSB0`; substitute the actual port where needed.

*Prepare the adapter.* Two Mint services can interfere with an adapter. `brltty` (Braille display support) claims adapters with a CH340/CH341 chip, so the port appears in `dmesg` and then disconnects at once; ModemManager may send modem commands to any new serial port. If no Braille display or cellular modem is used, remove `brltty`, disable ModemManager, and then unplug and reconnect the adapter:

```
sudo apt remove brltty
sudo systemctl disable --now ModemManager
```

*Install inputattach.*

```
sudo apt install inputattach
```

*Test the connection.* Run `inputattach` in the foreground. It loads the `elo` kernel module and talks to the controller in Elo's 10-byte SmartSet protocol (used by IntelliTouch controllers) at 9600 baud:

```
sudo inputattach --elotouch /dev/ttyUSB0
```

To force re-attach (if needed):

```
sudo modprobe -r elo
```

Leave it running and, in a second terminal, confirm that the touchscreen was registered:

```
sudo dmesg | tail
```

A line such as `input: Elo Serial TouchScreen` should appear. Tapping the screen should now move the pointer; for a closer look, run `sudo evtest`, choose the Elo device, and touch the screen: coordinate events should be printed.

If nothing registers, the controller uses a different Elo protocol. Stop the command with `Ctrl+C` and try each of these in turn:

```
# (Standard 10-byte Elo SmartSet — most common)
sudo inputattach --elotouch  /dev/ttyUSB0

# (4-byte Elo protocol)
sudo inputattach --elo4002 /dev/ttyUSB0

# (6-byte Elo protocol)
sudo inputattach --elo271-140 /dev/ttyUSB0

sudo inputattach --elo261-281 /dev/ttyUSB0
```

These are Elo's 4-byte, 6-byte and 3-byte protocols, named after the controller models that use them. Their short forms are `-elo4b`, `-elo6b` and `-elo3b` (and `-elo` for `--elotouch`), with a single dash. To see the exact option names supported by the installed version, run `inputattach --help | grep -i elo`. If the controller has been set to a speed other than 9600 baud, add `--baud 19200` (or that speed) before the protocol option, for example `sudo inputattach --baud 19200 --elotouch /dev/ttyUSB0`. Stop the test with `Ctrl+C` once a working option is found.

*Attach it automatically at every boot.* Create a systemd service:

```
sudo nano /etc/systemd/system/elo-touch.service
```

```
[Unit]
Description=Elo serial touchscreen
After=dev-ttyUSB0.device
Requires=dev-ttyUSB0.device

[Service]
Type=simple
ExecStart=/usr/bin/inputattach --elotouch /dev/ttyUSB0
Restart=on-failure
RestartSec=5

[Install]
WantedBy=multi-user.target
```

In the `ExecStart` line, use the port and options (protocol, and `--baud` if needed) that worked in the test. If the port is not `/dev/ttyUSB0`, change the `dev-ttyUSB0.device` lines to match (for example `dev-ttyUSB1.device` for `/dev/ttyUSB1`). Then load, enable and start the service:

```
sudo systemctl daemon-reload
sudo systemctl enable --now elo-touch.service
```

Check that it is running with `systemctl status elo-touch.service`.

*Alternative: Elo's own driver.* Elo also publishes its own Linux serial driver with configuration and calibration utilities: see Elo's Linux driver downloads at https://elosupport.elotouch.com/hc/en-us/articles/33699338540183-Linux-Touch-Drivers and follow the installation instructions included with it. Consider it only if the kernel driver does not recognise the controller, or if Elo-specific features (such as right-click emulation or touch beep settings) are needed. The `inputattach` method is simpler and keeps working across kernel updates without reinstalling anything. Use either that driver or `inputattach`, not both.

### Step 2: Check the device name

```
xinput list
```

Note the name of the Elo entry (for example `Elo TouchSystems ...` or `Elo Serial TouchScreen`). If the screen does not respond at all, `sudo evtest` lists the input devices and shows whether touches arrive.

### Step 3: Use the evdev driver for the touchscreen

Mint's default input driver ignores the calibration that `xinput_calibrator` produces, so assign the touchscreen to the `evdev` driver instead. Install the driver and the calibration tool, create the configuration file, then log out and back in (or reboot).

```
sudo apt install xserver-xorg-input-evdev xinput-calibrator
sudo mkdir -p /etc/X11/xorg.conf.d
sudo nano /etc/X11/xorg.conf.d/99-elo-touch.conf
```

```
Section "InputClass"
    Identifier "Elo touchscreen"
    MatchProduct "Elo"
    MatchDevicePath "/dev/input/event*"
    Driver "evdev"
EndSection
```

### Step 4: Calibrate

```
xinput_calibrator
```

Tap each of the four targets as it appears. When it finishes, the tool prints a `Section "InputClass" ... EndSection` block. Add the `Option "Calibration" ...` line it prints (and `Option "SwapAxes" ...` if it prints one) to the block in `/etc/X11/xorg.conf.d/99-elo-touch.conf` (open it with `sudo nano`), so it reads, for example, as shown below. Then log out and back in (or reboot); the calibration then applies at every login. If the X or Y direction is reversed, add `Option "InvertX" "on"` or `Option "InvertY" "on"`, or rerun `xinput_calibrator`.

```
Section "InputClass"
    Identifier "Elo touchscreen"
    MatchProduct "Elo"
    MatchDevicePath "/dev/input/event*"
    Driver "evdev"
    Option "Calibration" "3929 167 3864 185"
    Option "SwapAxes" "0"
EndSection
```

### Step 5: Two monitors (only if the PC has more than one display)

Touches are spread over all displays until the touchscreen is tied to its own output. Find the output name (for example `HDMI-1`):

```
xrandr --listmonitors
```

Then map the touch device to it, using the device name from Step 2:

```
xinput map-to-output "Elo TouchSystems ..." HDMI-1
```

This lasts until logout. To apply it at every login, add the same command in **Menu**, then **Startup Applications** (click **+**, then **Custom command**, and set a delay of a few seconds).

## eGalax touchscreen

Many unbranded touchscreens, including the one in a converted TouchTunes Maestro, use a touch controller made by EETI (eGalax). The Windows driver for it is named "eGalaxTouch". Linux Mint does not need that driver: the kernel already includes drivers for eGalax controllers, so nothing has to be downloaded. The eGalax controller board sits behind the screen and connects to the PC with a serial (RS-232, 9-pin) cable. The kernel's `egalax_ts_serial` module drives it, and the `inputattach` utility attaches that module to the serial port. The kernel does not do this by itself, so a systemd service runs `inputattach` at every boot. Current PCs have no serial (RS-232) port, so the serial cable is plugged into an RS-232 to USB adapter, and the adapter into a USB port on the PC.

Calibration made with the eGalax utility on Windows is stored by that utility, not in the controller, so it does not carry over. The screen must be calibrated again on Linux (Step 4).

These steps assume the default Cinnamon desktop on X11. Install the tools used below once:

```
sudo apt update
sudo apt install xinput xinput-calibrator xserver-xorg-input-evdev evtest inputattach
```

### Step 1: Connect the touch controller

First confirm that the Mint kernel includes the eGalax serial driver. This command must print the module's details, not an error:

```
modinfo egalax_ts_serial
```

*Find the serial port.* Plug in the RS-232 cable and list the serial ports the kernel found:

```
sudo dmesg | grep -i tty
```

The adapter shows up as `/dev/ttyUSB0` (or `/dev/ttyUSB1` and so on if more than one adapter is connected). The commands below use `/dev/ttyUSB0`; substitute the actual port where needed. Remove `brltty` and disable ModemManager as described under "ELO ET2002L touchscreen", Step 1 (*Prepare the adapter*), so that they do not take over the adapter.

*Optional: check that the controller sends data.* Set the port to 9600 baud and print the raw bytes it receives, then touch the screen. Lines of hexadecimal data should appear with each touch. Stop it with `Ctrl+C`:

```
sudo stty -F /dev/ttyUSB0 9600 raw
sudo cat /dev/ttyUSB0 | xxd
```

If nothing appears, the port is wrong, the cable is not connected, or the controller is set to a different speed (see "If the serial touchscreen does not respond" below).

*Test the connection.* Run `inputattach` in the foreground. It loads the `egalax_ts_serial` kernel module and talks to the controller at 9600 baud:

```
sudo inputattach --eetiegalax /dev/ttyUSB0
```

Leave it running and, in a second terminal, confirm that the touchscreen was registered:

```
sudo dmesg | tail
```

A line such as `input: EETI eGalaxTouch Serial TouchScreen` should appear. Tapping the screen should now move the pointer (possibly to the wrong place until it is calibrated). For a closer look, run `sudo evtest`, choose the eGalax device, and touch the screen: coordinate events should be printed. Stop the test with `Ctrl+C`. The short form of the option is `-eeti`, with a single dash.

*Attach it automatically at every boot.* Create a systemd service:

```
sudo nano /etc/systemd/system/egalax-touch.service
```

```
[Unit]
Description=eGalax serial touchscreen
After=dev-ttyUSB0.device
Requires=dev-ttyUSB0.device

[Service]
Type=simple
ExecStart=/usr/bin/inputattach --eetiegalax /dev/ttyUSB0
Restart=on-failure
RestartSec=5

[Install]
WantedBy=multi-user.target
```

If the port is not `/dev/ttyUSB0`, change it in the `ExecStart` line and in the `dev-ttyUSB0.device` lines (for example `dev-ttyUSB1.device` for `/dev/ttyUSB1`). Then load, enable and start the service:

```
sudo systemctl daemon-reload
sudo systemctl enable --now egalax-touch.service
```

Check that it is running with `systemctl status egalax-touch.service`.

*If the serial touchscreen does not respond.* Check the following:

- The port is correct and no other program holds it. `sudo fuser /dev/ttyUSB0` prints nothing when the port is free.
- The adapter stays connected. If `sudo dmesg | grep -i ttyUSB` shows it connecting and then disconnecting at once, `brltty` is still installed.
- The controller runs at 9600 baud, its factory default. If it was set to another speed, add `--baud 19200` (or that speed) before the protocol option, for example `sudo inputattach --baud 19200 --eetiegalax /dev/ttyUSB0`, or set it back to 9600 with the eGalax utility on a Windows PC.
- The installed `inputattach` supports eGalax: `inputattach --help | grep -i eeti` must print a line.

### Step 2: Check the device name

```
xinput list
```

Note the name of the eGalax entry (normally `EETI eGalaxTouch Serial TouchScreen`). If the screen does not respond at all, `sudo evtest` lists the input devices and shows whether touches arrive.

### Step 3: Use the evdev driver for the touchscreen

Mint's default input driver ignores the calibration that `xinput_calibrator` produces, so assign the touchscreen to the `evdev` driver instead. Create the configuration file, then log out and back in (or reboot):

```
sudo mkdir -p /etc/X11/xorg.conf.d
sudo nano /etc/X11/xorg.conf.d/99-egalax-touch.conf
```

```
Section "InputClass"
    Identifier "eGalax touchscreen"
    MatchProduct "eGalax"
    MatchDevicePath "/dev/input/event*"
    Driver "evdev"
EndSection
```

`MatchProduct` matches any device whose name contains the given text. If the name noted in Step 2 does not contain `eGalax`, use part of that name instead.

### Step 4: Calibrate

```
xinput_calibrator
```

Tap each of the four targets as it appears. When it finishes, the tool prints a `Section "InputClass" ... EndSection` block. Add the `Option "Calibration" ...` line it prints (and `Option "SwapAxes" ...` if it prints one) to the block in `/etc/X11/xorg.conf.d/99-egalax-touch.conf` (open it with `sudo nano`), so it reads, for example, as shown below. Then log out and back in (or reboot); the calibration then applies at every login. If the X or Y direction is reversed, add `Option "InvertX" "on"` or `Option "InvertY" "on"`, or rerun `xinput_calibrator`.

```
Section "InputClass"
    Identifier "eGalax touchscreen"
    MatchProduct "eGalax"
    MatchDevicePath "/dev/input/event*"
    Driver "evdev"
    Option "Calibration" "102 1945 102 1945"
    Option "SwapAxes" "0"
EndSection
```

The driver reports positions from 0 to 2047 on each axis, so the calibration values fall in that range (the example values above are typical).

### Step 5: Two monitors (only if the PC has more than one display)

Touches are spread over all displays until the touchscreen is tied to its own output. Find the output name (for example `HDMI-1`):

```
xrandr --listmonitors
```

Then map the touch device to it, using the device name from Step 2:

```
xinput map-to-output "EETI eGalaxTouch Serial TouchScreen" HDMI-1
```

This lasts until logout. To apply it at every login, add the same command in **Menu**, then **Startup Applications** (click **+**, then **Custom command**, and set a delay of a few seconds).

## Kiosk Mode Settings

A jukebox must stay on and unlocked at all times. The application shows its own screensaver when idle, so the operating system must never turn off the display, never start its own screensaver, never lock the screen after a timeout, and never sleep or hibernate. The steps below turn all of these off and sign the kiosk account in automatically after a reboot or power cut.

These steps assume the default Cinnamon desktop on X11. They work in three layers: Cinnamon's own idle and power settings, the X11 display power management (DPMS) underneath it, and systemd suspend as the final safety net.

### Step 1: Cinnamon idle, screensaver and power settings

Run these as the account that runs the application, **without** `sudo` (they are per-user settings):

```
gsettings set org.cinnamon.desktop.session idle-delay 0
gsettings set org.cinnamon.desktop.screensaver lock-enabled false
gsettings set org.cinnamon.settings-daemon.plugins.power sleep-display-ac 0
gsettings set org.cinnamon.settings-daemon.plugins.power sleep-inactive-ac-timeout 0
gsettings set org.cinnamon.settings-daemon.plugins.power sleep-inactive-ac-type 'nothing'
gsettings set org.cinnamon.settings-daemon.plugins.power lock-on-suspend false
gsettings set org.cinnamon.settings-daemon.plugins.power idle-dim-battery false
```

What they do:

- `idle-delay 0`: the session is never considered idle, so the Cinnamon screensaver and lock never start.
- `lock-enabled false`: the screen is never locked.
- `sleep-display-ac 0`: the display is never turned off on mains power.
- `sleep-inactive-ac-timeout 0` and `sleep-inactive-ac-type 'nothing'`: the PC never suspends when idle.
- `lock-on-suspend false`: no lock screen if the PC is ever woken from sleep.
- `idle-dim-battery false`: the screen is not dimmed when idle (this only matters on a PC with a battery).

The same settings are in **System Settings**, then **Screensaver** (set "Delay before starting the screensaver" to **Never** and turn off both lock options) and **System Settings**, then **Power Management** (set "Turn off the screen when inactive" and "Suspend when inactive" to **Never**).

### Step 2: Disable X11 screen blanking and DPMS system-wide

This covers anything Cinnamon misses, including the login screen:

```
sudo mkdir -p /etc/X11/xorg.conf.d
sudo nano /etc/X11/xorg.conf.d/10-no-blanking.conf
```

```
Section "ServerFlags"
    Option "BlankTime"   "0"
    Option "StandbyTime" "0"
    Option "SuspendTime" "0"
    Option "OffTime"     "0"
EndSection

Section "Extensions"
    Option "DPMS" "Disable"
EndSection
```

As an extra safeguard, add a startup entry in **Menu**, then **Startup Applications** (click **+**, then **Custom command**) with this command (with DPMS disabled above, `xset -dpms` only prints a harmless warning):

```
sh -c "sleep 10; xset s off; xset s noblank; xset -dpms"
```

### Step 3: Block suspend and hibernate at the system level

```
sudo systemctl mask sleep.target suspend.target hibernate.target hybrid-sleep.target
```

Nothing can then put the PC to sleep: not an idle timer, the menu, or a stray power-key event. To undo it later, run the same command with `unmask` in place of `mask`.

### Step 4 (optional): Sign in automatically

So the jukebox comes back by itself after a reboot, skip the login screen and sign the kiosk account in automatically. Either use the GUI or edit the configuration file.

**GUI:** open **System Settings**, then **Login Window**, then **Users**, set **Automatic login** to the kiosk account, and leave the delay at 0.

**Configuration file:** open the LightDM configuration:

```
sudo nano /etc/lightdm/lightdm.conf
```

Under the `[Seat:*]` section (add the section if it is missing), add these lines, using the account's user name in place of `kiosk`:

```
[Seat:*]
autologin-user=kiosk
autologin-user-timeout=0
```

Reboot to confirm the PC goes straight to the desktop. The account keeps its password for `sudo` and remote (SSH) access.

**Avoid the keyring prompt:** with automatic sign-in, no password is typed, so the account's login keyring (where saved passwords are kept) stays locked. Anything that reads a saved password, such as a saved Wi-Fi password or a web browser, then shows an "Unlock login keyring" prompt over the jukebox screen. To prevent it:

- **Wi-Fi:** open the network's settings, and on the **Details** tab tick **Make available to other users**. The password is then stored system-wide instead of in the keyring.
- **Keyring in general:** open **Passwords and Keys** (Seahorse), right-click the **Login** keyring, choose **Change Password**, enter the current password, and leave the new password blank. The keyring then never needs unlocking. Saved passwords are then stored unencrypted on disk, which is acceptable for a PC in a locked cabinet.

### Step 5: Stop automatic updates

Unlike Windows, Linux Mint never restarts the PC by itself to finish an update. It can, however, install updates automatically in the background. That can replace Java, VLC or system libraries while JukeANator is using them, which can make the running application fail at any time, and a new kernel or driver only takes effect at the next reboot, when nobody is there to check that the jukebox still works. On a jukebox, updates are therefore installed by hand.

**Why this is acceptable on a jukebox PC.** A jukebox PC is an embedded appliance that runs one application. Nobody browses the web, reads email or opens downloaded files on it, which is how most PCs are attacked, and "Network Security" below makes it accept no incoming connections at all. Its only network traffic is outgoing HTTPS (port 443) that the application itself starts:

- **To the master** (`app.master-instance-url`, for example `https://www.jukeanator.com`): the slave's WebSocket (STOMP) connection to its master, and, for both standalone and slave jukeboxes, provisioning a license key or extend code with the license server. Automatic downloads of new application WARs, when added, will also come from the master.
- **To the song metadata services**, while the song scanner runs: MusicBrainz (`musicbrainz.org`), the Cover Art Archive (`coverartarchive.org`) and Discogs (`api.discogs.com`), for album details and cover art.

With so little exposure, an update that breaks the jukebox in the middle of a busy night does more harm than waiting a few weeks for a security update. So the updates are installed by hand during a maintenance visit instead (see "Maintenance visits" below).

**Turn off automatic updates.** Open **Update Manager** (**Menu**, then **Update Manager**), then **Edit**, then **Preferences**, and on the **Automation** tab turn off **Apply updates automatically**. Leave **Remove obsolete kernels and dependencies** off as well, so a working kernel is never removed. Automatic updates are off on a new Linux Mint install, so this normally only confirms the setting.

Some installs also have Ubuntu's `unattended-upgrades` package, which installs security updates by itself. Check for it:

```
apt-config dump | grep -E 'Periodic::(Update-Package-Lists|Unattended-Upgrade)'
```

If it prints `APT::Periodic::Unattended-Upgrade "1";`, turn it off by creating the file with `sudo xed /etc/apt/apt.conf.d/99-jukebox-no-auto-upgrades`, putting these two lines in it, and saving:

```
APT::Periodic::Update-Package-Lists "0";
APT::Periodic::Unattended-Upgrade "0";
```

Run the check again; both values must now be `"0"`. To undo it later, delete the file with `sudo rm /etc/apt/apt.conf.d/99-jukebox-no-auto-upgrades`.

**Maintenance visits.** Turning off automatic updates also stops security fixes, so install them by hand every month or two, at a time the location is closed:

- Open **Update Manager**, click **Refresh**, then **Install Updates**, and enter the account's password when asked.
- Reboot afterwards (Update Manager shows a reboot notice when a new kernel was installed).
- Check that the PC comes back by itself to JukeANator full screen (see "Verify" under "Auto-Start JukeANator at Power-On").

### Verify

Reboot, then run:

```
xset q
gsettings get org.cinnamon.desktop.session idle-delay
```

`xset q` must show `timeout:  0` under **Screen Saver**, and must end with `Server does not have the DPMS Extension` (because Step 2 removes DPMS entirely) or, if Step 2 was skipped, `DPMS is Disabled`. The second command must print `uint32 0`.

If the session is ever switched to Wayland at the login screen, Step 2 and the `xset` startup entry have no effect; Steps 1 and 3 still apply.

## Auto-Start JukeANator at Power-On

With the steps below, switching the PC on ends with JukeANator running full screen on top of everything: the PC boots, signs the kiosk account in automatically (Step 4 under "Kiosk Mode Settings"), and the sign-in starts `go.sh`.

### Step 1: Power on after a power cut (BIOS/UEFI)

So the PC also starts when the cabinet's power is switched on or comes back after an outage, enter the BIOS/UEFI setup (usually by pressing `Del`, `F2` or `F10` right after power-on) and set the power-loss option to **Power On**. Its name depends on the manufacturer, for example **Restore on AC Power Loss**, **AC Back**, **After Power Failure** or **AC Recovery**. Save and exit.

### Step 2: Keep the jukebox window on top

The application already fills the screen in full-screen mode. To also keep other windows from appearing over it, set this setting to `true` in the external `application.yml` (in `--app.config-dir`), or set **Always on top** to `true` on the User Interface tab of the Settings screen. It is `false` by default:

```
user-interface:
  always-on-top: true
```

### Step 3: Start go.sh at sign-in

Add `go.sh` to the kiosk account's autostart entries, while signed in as the kiosk account. Either use **Menu**, then **Startup Applications**, click **+**, then **Custom command**, enter the full path to `go.sh` as the command (for example `/home/kiosk/jukeanator/go.sh`; `~` is not expanded here), and set **Startup delay** to 10 seconds. Or create the entry file directly:

```
mkdir -p ~/.config/autostart
nano ~/.config/autostart/jukeanator.desktop
```

```
[Desktop Entry]
Type=Application
Name=JukeANator
Exec=/home/kiosk/jukeanator/go.sh
X-GNOME-Autostart-enabled=true
X-GNOME-Autostart-Delay=10
```

Use the real path to `go.sh` on the `Exec=` line. `go.sh` must be executable (`chmod +x go.sh`). The 10-second delay gives the sound system and the display settings time to start before the application does. The environment variables in `~/.profile` are loaded at sign-in, so the application started this way sees them.

### Verify

Switch the PC off at the wall or cabinet switch, then switch it on again. Without touching anything, it must boot, sign in, and show JukeANator full screen.

### If JukeANator is found not running

`go.sh` restarts JukeANator after a crash (see "Install JukeANator"), so if it is not running, it was usually closed on purpose, or the PC shut down or restarted and did not come back to the jukebox. To find out which:

- **Check the end of the log.** Open `logs/jukeanator-service.log` (in the folder holding `go.sh`) or, for an earlier day, the dated file next to it. If the last lines include `Shutting down SongPlayerService`, JukeANator was closed normally: by **Exit** on the Admin screen, by the session ending, or by the PC shutting down or restarting. If the log simply stops, the process was killed without warning or the power was cut.
- **Check the system journal.** In a terminal, `last -x reboot shutdown | head` lists recent restarts and shutdowns. `journalctl --list-boots` lists each boot; `journalctl -b -1 -e` shows the end of the previous boot. If it ends with normal shutdown messages, the PC was shut down or restarted on purpose; if it just stops, the power was cut or the PC froze.
- **Check for restarts and crash reports.** `logs/restarts.log` lists every automatic restart and its exit code. Any `logs/hs_err_pid*.log` file is a Java crash report; keep it for support.
- **If the PC restarted but JukeANator did not come back,** check the automatic sign-in (Step 4 under "Kiosk Mode Settings") and the autostart entry (Step 3 above), then repeat the test under "Verify".
- **If JukeANator stopped around the time updates were installed,** `/var/log/apt/history.log` lists every package installation with its date and time. If updates were installed when nobody was doing maintenance, turn off automatic updates (Step 5 under "Kiosk Mode Settings").

## Network Security

At a location the jukebox is usually on the bar's Wi-Fi, often an open guest network shared with anyone nearby. The jukebox never needs to accept a connection from that network: it only makes outgoing connections, the same way a web browser does: to the master (`app.master-instance-url`, which is also the license server), and, while the song scanner runs, to the song metadata services (see "Kiosk Mode Settings", Step 5). Patrons use the JukeANator Mobile App, which connects to the master, not to the jukebox. The steps below make the PC accept nothing from the network. Do them before the jukebox is connected to a location's Wi-Fi.

### Step 1: Turn on the firewall

Linux Mint includes the `ufw` firewall but leaves it off. Turn it on so it blocks every incoming connection and allows outgoing ones:

```
sudo ufw default deny incoming
sudo ufw default allow outgoing
sudo ufw enable
```

It stays on after a restart. Check it with `sudo ufw status verbose`, which must show `Status: active` and `deny (incoming)`. The same settings are in the **Firewall Configuration** app (**Menu**, then **Firewall Configuration**).

### Step 2: Accept connections from this PC only

By default the application listens on every network connection (port 8080). In the external `application.yml` (in `--app.config-dir`), add `address: 127.0.0.1` inside the `server:` section, then restart the application. A file created by the application on its first run already has a `server:` section, holding compression settings; with the line added, it reads:

```
server:
  address: 127.0.0.1
  compression:
    enabled: true
    mime-types: application/json,text/html,text/css,text/javascript,application/javascript
    min-response-size: 2KB
```

If the file has no `server:` section, add these two lines at the end instead:

```
server:
  address: 127.0.0.1
```

Never add a second `server:` line to the file: the application then fails to start, reporting a duplicate key.

The jukebox screen talks to the application inside the same program, so nothing else needs port 8080. The templates [docs/application-slave-mode.yml](docs/application-slave-mode.yml) and [docs/application-standalone-mode.yml](docs/application-standalone-mode.yml) already contain these lines. Leave them out only for a standalone jukebox whose Web Interface must be opened from phones or computers on the local network.

Stream to Device needs those connections, so turning it on in the Settings screen replaces `address: 127.0.0.1` with `address: 0.0.0.0` (every network connection), effective after a restart. The result screen then shows the firewall command that lets the local network in. See [docs/StreamToDeviceAwayFromHome.md](docs/StreamToDeviceAwayFromHome.md).

### Step 3: Check that MySQL is local-only (only if MySQL is installed)

On Linux Mint, MySQL accepts connections from this PC only by default. Check it:

```
sudo ss -tlnp | grep -E ':3306|:33060'
```

Both lines must show `127.0.0.1` as the local address. If either shows `0.0.0.0` or `*`, open `/etc/mysql/mysql.conf.d/mysqld.cnf` with `sudo xed`, set these two lines under `[mysqld]`, and restart MySQL with `sudo systemctl restart mysql`:

```
bind-address = 127.0.0.1
mysqlx-bind-address = 127.0.0.1
```

### Step 4: No remote access services

A standard Linux Mint install runs no SSH server or file sharing. Check what accepts connections:

```
sudo ss -tlnp
```

Apart from `127.0.0.1` or `[::1]` entries, only `127.0.0.53` (the system's name lookup) is expected. If `sshd` appears and nobody needs to sign in to the jukebox remotely, remove it with `sudo apt remove openssh-server`; if `smbd` appears, remove file sharing with `sudo apt remove samba`. The firewall (Step 1) blocks them in any case.

### Step 5: Use HTTPS to reach the master

On an open network, others nearby can read unencrypted traffic, including the jukebox's location API key. Once the master has its HTTPS certificate, set the master address in the external `application.yml` to its `https://` form:

```
app:
  master-instance-url: https://www.jukeanator.com
```

Never use an `http://` master address on a location's network. The master address is also the license server, so licensing uses the same `https://` address.

### Step 6: Keep the Wi-Fi connection up

- Connect the jukebox to a network without a sign-in ("accept the terms") page. The jukebox cannot click through one, and many networks show it again every few days. A staff network, a network just for the jukebox, or a small 4G/5G router dedicated to the jukebox is more dependable than an open guest network.
- In **Network Connections** (**Menu**, then **Advanced Network Configuration**), open the Wi-Fi connection and, on the **General** tab, tick **Connect automatically with priority**.
- Turn off Wi-Fi power saving, which can drop an idle connection. Create the file with `sudo xed /etc/NetworkManager/conf.d/wifi-powersave-off.conf`, put these two lines in it, save, and restart networking with `sudo systemctl restart NetworkManager`:

```
[connection]
wifi.powersave = 2
```

The application reconnects to the master on its own after the connection drops.

### Step 7: Keep up with security updates

"Kiosk Mode Settings", Step 5 stops automatic updates. On a public network, installing security updates by hand with **Update Manager** every month or two matters more (see "Maintenance visits" there).

### Verify

With the application running:

```
sudo ss -tlnp | grep -E ':8080|:3306|:33060'
sudo ufw status verbose
```

Every listening line must show `127.0.0.1` (or `[::1]`) as the local address, never `0.0.0.0`, `*` or `[::]`, and the firewall must show `Status: active`.
