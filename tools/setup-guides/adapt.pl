#!/usr/bin/perl
# Adapts WindowsConfig.md / LinuxConfig.md for the public website: replaces links to repo-only
# documents and the build-from-source steps. Each replacement must match exactly once or more, so
# the script stops with "Not found: ..." if the guide's wording changed; update the text here then.
# Run through generate.sh. Usage: perl adapt.pl windows|linux in.md out.md
use strict;
use warnings;

my ($os, $in, $out) = @ARGV;
open(my $fh, '<:raw', $in) or die "$in: $!";
local $/;
my $t = <$fh>;
close $fh;
$t =~ s/\r\n/\n/g;

sub rep {
  my ($tref, $from, $to) = @_;
  my $n = ($$tref =~ s/\Q$from\E/$to/g);
  die "Not found: $from\n" unless $n;
}

my $other = $os eq 'windows'
  ? 'For a Linux Mint PC, see the [Linux Setup Guide](/linux_setup.html).'
  : 'For a Windows PC, see the [Windows Setup Guide](/windows_setup.html).';
my $otherMd = $os eq 'windows'
  ? 'For a Linux Mint PC, see [LinuxConfig.md](LinuxConfig.md).'
  : 'For a Windows PC, see [WindowsConfig.md](WindowsConfig.md).';
rep(\$t, "$otherMd For master mode and the optional MySQL database, see [MasterConfig.md](MasterConfig.md). For building from source and running the tests, see [README.md](README.md).",
  "$other JukeANator itself is downloaded from the [Download](/download.html) page.");

# Drop the hand-written section list; the page builds its own table of contents.
$t =~ s/The sections below are in the order they are normally done:\n\n(?:\d+\. [^\n]*\n)+\n/The sections below are in the order they are normally done.\n\n/ or die "section list";

# Get the WAR: download instead of building from source.
my ($dir, $tgt) = $os eq 'windows'
  ? ('C:\kiosk\jukeanator', "Copy `jukeanator-engine-0.0.1-SNAPSHOT.war` to the directory the application will run from (for example `C:\\kiosk\\jukeanator`). To build it from source, run this in a Command Prompt in the project directory (no separate Maven install is needed; see [README.md](README.md) for details):\n\n```\nmvnw.cmd clean package -DskipTests\n```\n\nThis creates `target\\jukeanator-engine-0.0.1-SNAPSHOT.war`.")
  : ('/home/kiosk/jukeanator', "Copy `jukeanator-engine-0.0.1-SNAPSHOT.war` to the directory the application will run from (for example `/home/kiosk/jukeanator`). To build it from source, run this in the project directory (no separate Maven install is needed; see [README.md](README.md) for details):\n\n```\n./mvnw clean package -DskipTests\n```\n\nThis creates `target/jukeanator-engine-0.0.1-SNAPSHOT.war`.");
rep(\$t, $tgt, "Download [jukeanator-engine-0.0.1-SNAPSHOT.war](/temp/jukeanator-engine-0.0.1-SNAPSHOT.war) (see the [Download](/download.html) page) and save it in the directory the application will run from (for example `$dir`).");

rep(\$t, 'Standalone and slave installs need these variables (master mode needs more; see [MasterConfig.md](MasterConfig.md)):',
  'Standalone and slave installs use these variables:');
rep(\$t, '- `DISCOGS_CONSUMER_KEY`: Discogs API consumer key (song metadata / internet search)',
  '- `DISCOGS_CONSUMER_KEY`: Discogs API consumer key (song metadata / internet search). Create a free Discogs account, then register an application under https://www.discogs.com/settings/developers to get the key and secret');
rep(\$t, 'By default the application stores its data as files under `--app.data-dir`. To store it in MySQL instead, see [MasterConfig.md](MasterConfig.md).',
  'By default the application stores its data as files under `--app.data-dir`, which is all a jukebox needs. To store it in a MySQL database instead, [contact us](/contact.html).');
rep(\$t, ' The templates [docs/application-slave-mode.yml](docs/application-slave-mode.yml) and [docs/application-standalone-mode.yml](docs/application-standalone-mode.yml) already contain these lines.', '');

rep(\$t, '[Videos and Karaoke](docs/VideoKaraoke.md)', '[Videos and Karaoke](/karaoke.html)');

if ($os eq 'windows') {
  rep(\$t, 'A copy is kept in `C:\kiosk`; newer versions are available from the Downloads page of EETI\'s site, https://www.eeti.com/.',
    'Download it (or a newer version) from the Downloads page of EETI\'s site, https://www.eeti.com/.');
}

open(my $o, '>:raw', $out) or die "$out: $!";
print $o $t;
close $o;
