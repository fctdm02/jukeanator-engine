# Rip CD

The purple **Rip CD** button in the Admin panel, above **Rescan Library**, turns an audio CD into an album in the song library. It works the same on Windows 11 and Linux Mint, and needs a CD drive (internal or USB). No other software has to be installed.

Songs are saved as MP3 at 320 kbps, constant bit rate, which is the highest MP3 quality.

## Using the wizard

Use **Next** and **Back**, or click a tab. A tab can be opened once the tabs before it are complete; **Next** says what is still missing.

1. **Select CD.** Insert the CD and press **Refresh**. Confirm that you have the right to copy the CD; this is asked for every CD.
2. **Identify.** The CD is looked up at MusicBrainz. Choose the release that matches best. If none does, search by artist and album, or press **Enter by hand**.
3. **Tracks.** Correct song artists, track numbers and song names. Clear the **Rip** box to leave a track out.
4. **Album Info.** Check the cover art, release year and record label. This is the same internet search as Edit Album.
5. **Add to Library.** Check the folders and press **Start rip**. When all tracks are ripped, the button becomes **Add to library**; press it to finish. The wizard then shows how many songs were added. **Rip another CD** ejects the disc and starts again.

The other tabs can still be opened and corrected during the rip. If a track fails, clean the disc and press **Start rip** again; finished tracks are kept.

## Where the album goes

- With genres: `Genre/Artist/Album`. Pick a genre from the list, or pick **New genre...** and type a name that is not in the list. The folder is created if it does not exist.
- Ignored genres are in the list too, marked `(ignored)`. The album is saved there, but is not shown until the genre is un-ignored; see `IgnoredGenres.md`.
- Without genres: `Artist/Album`.
- Compilations: the album artist and the artist folder are `Compilations`. Internet searches use `Various Artists` instead, the name used by MusicBrainz. The Compilation box is ticked automatically when the song artists differ, and can be changed.
- Multi-disc releases: the disc number is added to the album folder, as in `Album - Disc 1`.
- The `Soundtracks` genre has no artist folder: `Soundtracks/Album`.

Song files are named `Song Artist - 01 - Song Name.mp3`. Characters that Windows does not allow are replaced on both systems, so `AC/DC` becomes `AC-DC` in the file name. A hyphen in an artist's name becomes a space where it would be mistaken for the track number, as in `Blink-182`. The tags inside the file keep the names as entered.

An album folder that already exists is never changed. Enter another album folder name instead.

Adding the album scans the library (unless its genre is ignored), exactly as **Rescan Library** does, except that it does not search the internet for other albums with missing information. If the license's album or song limit keeps the album out, the wizard says so; the files are saved all the same.

## Settings that matter

- `song-library.requires-metadata`: if true, the release year and record label must be filled in.
- `song-library.use-genre`: decides whether the genre folder is asked for.
- `song-library.disable-internet-search`: applies to scans only. The wizard's lookups still run, like those of Edit Album.

## If something goes wrong

- **No CD drive was found.** Connect the drive and press **Refresh**, or type its name (`D:` on Windows, `/dev/sr0` on Linux).
- **No access to the drive on Linux.** Add the account to the `cdrom` group; see `LinuxConfig.md`.
- **A track fails.** A sector that cannot be read is tried several times, and then the track fails. It is never saved with a gap in it.
- **The library could not be scanned.** The album has been saved; use **Rescan Library** to add it.

Unfinished work is kept in the `cd-rip` folder of the data directory and is deleted by **Cancel**, or the next time the wizard starts.

## Copyright

The wizard asks the operator to confirm the right to copy each CD. It does not check this, and nothing in the application states that such copying is legal.

## For developers

- `domain/cdripper`: `WindowsCdDrives` and `LinuxCdDrives` read the disc through JNA; `CdRipperServiceImpl` does the rest. `RipCdCard` is the wizard.
- The MusicBrainz disc ID is calculated from the disc's track layout (`DiscToc`), so it is the same on both systems.
- The MP3 encoder is `io.github.raphimc:jump3r`, a Java port of LAME, licensed under the LGPL.
- Tests: `CdRipperTest`, tagged `cd-rip`, is not part of the normal suite. In Eclipse, right-click the class, then Run As, JUnit Test. With Maven: `./mvnw test -Pcd-rip-tests`, which also runs the normal suite. One test needs the internet. One needs an audio CD, and is skipped without one; `-Dcdrip.drive=D:` picks the drive.
