# Videos and Karaoke

A jukebox can play music videos and karaoke beside its music. The picture appears on a second display when there is one, and otherwise over the kiosk screen.

## What is needed

- A **Professional** license.
- `song-player.player-type: video-vlc`, with VLC 3.x installed. `winamp` and `vlc` play music only.
- `song-library.use-genre: true`.
- A top-level genre folder named `Videos`, `Karaoke`, or both. Upper and lower case do not matter.

If one of these is missing, both folders are skipped by the scan and nothing about them is shown. Music is not affected by any of this. After changing the player type or the license, press **Rescan Library**.

A folder that holds a file named `ignore.me` is skipped, like any other (see `IgnoredGenres.md`).

## Folders and file names

Put album folders below the genre folder, at any depth. For example:

- `Videos\Compilations\MTV Music Videos 1\A-Ha - Take On Me.mp4`
- `Karaoke\Sound Choice\SC2000 Series\2000\SC2002\SC2002-04 - Patsy Cline - Crazy.zip`

The folder that holds the files is the album. Every album is a compilation, and folders in between are never taken for artists.

**Videos** are named `Artist - Title`. A leading label such as `MTV MUSIC - ` is left out. Any other name becomes the title.

**Karaoke** can be:

- a `.zip` file that holds one `.mp3` and one `.cdg` file
- an `.mp3` and a `.cdg` file with the same name, side by side
- a video file

Karaoke files are named `Disc-Track - Artist - Title`. The disc number is never shown as the artist. `Cassidy, Eva` is shown as `Eva Cassidy`; the files are not renamed. If the name has no artist, the artist is `Unknown`.

Videos and karaoke appear in the **Genres** tab and in Search when **Video/Karaoke Only** is on. They do not appear on Home, in Hot Here or in a normal search. Background music never picks them, and they are not sent to jukeanator.com.

## Displays

**Two displays:** the second display shows the video or the lyrics, with the queue and the song that is playing. During music it shows the cover art instead. While the screensaver runs, it shows the screensaver's cover art.

**One display:** the video covers the kiosk screen.

- **Show Home** brings the kiosk screen back.
- **Show Video** returns to the video. So do 30 seconds without a touch.
- A new video does not cover the screen while somebody is using it.
- The screensaver waits until the video ends.

To use one display even though a second is connected, set `user-interface.use-second-display-for-video` to `false`.

## Singer name

When someone chooses a karaoke song, the kiosk and the Web UI ask who will sing. The name is optional. The video screen shows it after the song, for example `Crazy (Tom)`, both for the song now playing and for the songs up next. The queue screens show it first, for example `Tom - Crazy`.

## Web UI and phone app

Videos and karaoke are available when the Web UI or the phone app is connected directly to the jukebox (Private Server URL). They look and search the same as on the kiosk.

With **Stream to Device** on, the picture opens over the whole Web UI. The song queue is above the picture when the device is upright, and to its right when it is on its side. **Show Home** and **Show Video** work as on the kiosk.

- Phones play H.264 video with AAC sound in an `.mp4` file. The jukebox converts other videos while a device is streaming: the one that is playing, and the next one in the queue. This takes from a few seconds to about a minute, longer on a slow PC. Until it is done, the device shows the cover art without sound.
- Converted videos are kept in `device-media` in the data folder, at most 2 GB.
- Sound and picture are sent separately, so a video needs about twice its size in upload.
- The phone app needs a version with this feature. Older versions play the sound only.

## Settings

- `song-library.accepted-video-file-extensions`: the video files to add. The Settings screen shows it only when the player type is `video-vlc`.
- `user-interface.use-second-display-for-video`: see Displays above.

## Going back to an older version

A version without this feature cannot read videos and karaoke in the song library. Before going back, put a file named `ignore.me` in both folders and press **Rescan Library**.
