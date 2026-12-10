# Queue admin page

`/queue_admin.html` (for example `https://www.jukeanator.com/queue_admin.html`) lets an
administrator manage one location's song queue from any browser or phone, without the onsite
jukebox's admin panel. It works on the master server (any connected location) and on a standalone
or slave jukebox (its own location).

## Signing in

The page uses the same sign-in as the web UI and the other admin pages (`/admin/licenses.html`,
`/admin/activity.html`), and links to them. The account must have the `ROLE_ADMIN` role. To make an
account an administrator, see "Step 14" in [MasterConfig.md](../MasterConfig.md). Stop the app
before changing `user_account` by hand, and start it again afterwards (the app keeps all accounts
in memory). An admin who was already signed in must sign out and in again.

## Choosing a location

- **One location** (a standalone or slave jukebox, or a master serving one location): the page
  shows it directly, with no dropdown.
- **Several locations** (master): a dropdown lists every location the account can see, with
  offline jukeboxes marked. Nothing else is shown until a location is chosen; the whole page then
  works on that location. The last choice is remembered in the browser.

The song now playing is shown above the tabs.

## Queue tab

- Shows the queued songs in play order, with artist, album, who queued each song and its priority
  (P0 is background music).
- **Move up** and **Move down** move a song one place.
- **Remove** removes that song, after a confirmation. When the same song is queued more than once,
  the exact row clicked is removed.
- **Flush queue** removes every queued song, after a confirmation.
- The list refreshes every 5 seconds, and after every action.

None of these actions charge the admin any credits. Removing or flushing songs does not refund the
credits patrons paid for them (the same as the onsite admin panel). When background music is on,
the jukebox tops the queue back up with background songs after a remove or a flush.

## Search tab

- Search the location's library by song, artist or album. **Show more** loads further results.
- **Add** queues the song as a normal play (priority 1) at the end of the paid songs.
- No credits are used: the song is queued by the jukebox itself (shown as `LOCAL` in the queue),
  the same way songs queued from the onsite admin panel are.
- The queue's usual rules still apply. For example, a song that is already queued or was played
  recently is refused, and the reason is shown.

## Activity log

Every move, remove, flush and add is recorded in the activity log (`/admin/activity.html`) under
the admin's email address. A flush is recorded as "Queue flushed" with the number of songs removed.

## Limits

- On Free, Trial and Lite licenses the web UI's queue endpoints are blocked, so the page does not
  work on those jukeboxes.
- A private location (`location.private-locations`) is only available to the accounts listed for
  it, administrators included.
- If the jukebox is offline, actions fail with "This jukebox is offline right now."

## Server endpoints

All are `POST`, under `/api/locations/{locationId}/song-queue/`, and require `ROLE_ADMIN`. None of
them charge credits or apply the geo-fence.

- `admin/addSong`: body `{albumId, songId, priority, priorityPlay}` (`priorityPlay` must be
  present; the server ignores both and always queues as `LOCAL` at priority 1).
- `admin/moveSongUpInQueue`, `admin/moveSongDownInQueue`, `admin/removeSongFromQueue`: body
  `{albumId, songId, queuePosition}`, where `queuePosition` is the row's 0-based index in the
  queue. If that row no longer holds the song, the first matching entry is used.
- `flushQueue`: no body (this endpoint was already admin-only).

The page reads the queue, the song now playing and the library search with the existing public
`GET` endpoints.
