# Ignored genres

A genre can be ignored for part of the year, such as Christmas music. Its albums then disappear from the jukebox and the Web UI, but the music files stay where they are.

## Ignoring a genre

1. In the Admin panel, press **Edit Genres**.
2. Select the genre and press **Ignore this genre**. It moves to the **Ignored genres** list.
3. Press **Apply and Rescan**.

## Bringing it back

1. In the Admin panel, press **Edit Genres**.
2. Select the genre in the **Ignored genres** list and press **Un-ignore**.
3. Press **Apply and Rescan**.

Several genres can be changed at once; they need only one scan. Nothing changes until **Apply and Rescan** is pressed, and **Cancel** drops the changes. Canceling the scan also leaves the genres as they were.

## Typical uses

- **Christmas Music:** un-ignore it in early December, and ignore it again after Christmas Day.
- **Irish Music:** un-ignore it for St. Patrick's Day, and ignore it again the day after.

There is no automatic schedule.

## What happens to the rest

- **Queue:** all songs of an ignored genre are removed from the queue, including songs that patrons queued. A song that is already playing finishes.
- **Play counts:** they are kept, and return with the genre. **Reset Stats** clears them too.
- **New CDs:** Rip CD can save an album to an ignored genre. It appears once the genre is un-ignored.
- At least one genre must remain. Genres can only be ignored when `song-library.use-genre` is true.

## How it works

An ignored genre folder holds an empty file named `ignore.me`, and library scans skip any folder that has one. The file can also be created or deleted by hand, followed by **Rescan Library**. This works for an artist or album folder as well, but those are not shown in Edit Genres.
