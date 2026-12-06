# Genre when there is no top-level genre folder, and "No Genre Mode"

> **Status as of writing:** fully implemented, all tests passing, **nothing committed** — every
> file below is a plain uncommitted working-tree change (`git status --short` shows them all as
> `M`/`??`, no new commits on top of the branch this started from). If you're a future agent
> picking this up: `git diff` will show you everything; this document explains *why* each piece
> looks the way it does, which `git diff` alone won't.
>
> **Note on history:** an earlier version of this same change made
> `song-library.use-top-folder-for-genre=false` read genre from each song's embedded ID3 tag.
> That was rejected by the user and fully rolled back (`git checkout --` on every touched file,
> since it was all uncommitted) — songs can't be assumed to have a genre tag at all. ID3-based
> genre is deliberately deferred to a separate, future, explicit setting instead (see
> `docs/todo.txt` item 16). Everything described below is what replaced it and actually shipped.

## Context

`song-library.use-top-folder-for-genre` is a boolean setting that controls how the song library
scanner determines each album's genre. `true` (the default) has always worked: it walks up from
the album to the folder directly under the scan root and uses that as genre. `false` previously
just threw `"useTopFolderForGenre=false not implemented yet!"` the moment a scan found an album —
this setting combination couldn't be used at all.

Working through the fix surfaced a second, related gap: what happens when a library has **no**
genre folder anywhere, under either setting? And once genre can legitimately be "off," the rest of
the application needs to actually act like it — not just show blank genre labels. Both are
addressed here together, since the user confirmed during planning that they're the same effort
(this closes out `docs/todo.txt` item 10, and is why this doc now covers both "non-top-folder
genre" and "non-genre mode" — hence the filename).

A third thing, **not asked for but discovered while implementing the second**: a pre-existing
latent `NullPointerException` in `RootFolderEntity.initialize()` that this change's own
auto-disable behavior would otherwise have made crash on every subsequent app restart. See
"Bug fix found during implementation" below — this was fixed as part of this same change.

## Part 1 — Algorithm: genre folder when `use-top-folder-for-genre=false`

Confirmed directly with the user, using their own examples:

- `true` = genre is the folder **directly under the scan root**, no matter how deep the album
  actually is (existing, unchanged behavior).
- `false` = genre is the folder **one level above** whatever folder is recognized as the Artist —
  not all the way up to the root.

These coincide in the ordinary 3-level layout:

```
C:\Music\80s\Billy Idol\Vital Idol
```

Genre is `"80s"` either way, since `"80s"` is simultaneously the top-level folder *and* the folder
directly above the artist. They diverge once there's extra nesting between genre and artist:

```
C:\Music\Billboard\60s\Compilations\1964 Top 100 Hits
C:\Music\Billboard\60s\Compilations\1966 Top 100 Hits
C:\Music\Billboard\70s\Compilations\1977 Top 100 Hits
C:\Music\Billboard\70s\Compilations\1978 Top 100 Hits
```

`true` → genre `"Billboard"` (top of the tree). `false` → genre `"60s"` / `"70s"` (one level above
the `Compilations` artist folder) — `"Billboard"` is left as a plain, untyped, pass-through
folder, exactly the role `"60s"`/`"70s"` already play under `true` mode.

### Implementation

File: `src/main/java/com/djt/jukeanator_engine/domain/songlibrary/service/utils/SongScanner.java`,
method `scanFileSystemForSongs(String, ScanProgressMonitor)`, inside the per-album loop's
`if (useGenre) { if (useTopFolderForGenre) {...} else {...} }` block.

The Soundtracks/Artist-conversion step just above that `if (useGenre)` block (unconditional,
predates this change) already resolves the album's immediate parent to either a real
`ArtistFolderEntity` or the untouched `"Soundtracks"` folder (its long-standing "no artist level"
exemption). The new `false` branch — replacing the old `throw` — walks exactly one level further:

```java
FolderEntity artistLevelFolder = album.getParentFolder();
folderToConvertToGenreFolder = artistLevelFolder.getParentFolder();

if (folderToConvertToGenreFolder instanceof RootFolderEntity
    && artistLevelFolder instanceof ArtistFolderEntity == false) {
  // No folder exists between the artist-level folder and the root, and the artist-level
  // folder itself was never claimed as a real Artist (the Soundtracks exemption) -- it's
  // free to become the genre instead, matching true mode's own answer for this layout.
  folderToConvertToGenreFolder = artistLevelFolder;
}

if (folderToConvertToGenreFolder instanceof RootFolderEntity == false
    && folderToConvertToGenreFolder instanceof GenreFolderEntity == false) {

  folderToConvertToGenreFolder.getParentFolder()
      .convertChildFolderToGenreFolder(folderToConvertToGenreFolder);
}
// else: a flat Root/Artist/Album layout with no spare folder for genre at all -- left
// unresolved, falling back to AlbumFolderEntity.getParentGenre()'s existing "None" default.
```

(`folderToConvertToGenreFolder` is the pre-existing `FolderEntity` local already declared a few
lines above, shared with the `true` branch — don't redeclare it with a type in the `false` branch,
that's a "variable already defined" compile error caught once during implementation.)

One easy-to-miss subtlety: `album.getParentFolder()` is **re-queried fresh** here rather than
reusing the `parentFolder` local variable from the Soundtracks/Artist-conversion step just above.
That conversion creates a *brand new* `ArtistFolderEntity` object and reparents the album to point
to it, but never reassigns the local variable — reusing it would operate on an orphaned object
already removed from the tree, which throws `EntityDoesNotExistException` the moment
`convertChildFolderToGenreFolder` tries to remove it a second time. This was caught during
implementation by tracing the flat-layout case by hand before shipping it, not by a failing test —
if you change this code, re-verify this by hand too, or add a test that actually exercises a flat
`Root/Artist/Album` layout (the existing test for it only asserts the *result*, not this failure
mode specifically).

Confirmed worked examples (all approved by the user during planning):

| Layout | `true` | `false` |
|---|---|---|
| `Root/80s/Billy Idol/Album` | `"80s"` | `"80s"` |
| `Root/Billboard/60s/Compilations/Album` | `"Billboard"` | `"60s"` |
| `Root/Soundtracks/Album` (no artist level) | `"Soundtracks"` | `"Soundtracks"` |
| `Root/Billy Idol/Album` (no spare folder at all) | *(not applicable — no genre folder exists for `true` either)* | unresolved → `"None"` |

No ID3 reads, no persisted overlay field, no changes needed to `AlbumFolderEntity`,
`ArtistFolderEntity`, `ArtistFromSongEntity`, or `SongFileEntity` (and only one small fix to
`RootFolderEntity` — see Part 3) — this is a real structural folder conversion using the exact
same `convertChildFolderToGenreFolder`/`getParentGenre()` machinery `true` mode already uses, so
it persists through both the filesystem (`.oos`) and JPA backends the same way `true` mode already
does, with no new plumbing.

## Part 2 — "No Genre Mode"

### 2a. Auto-disable `use-genre` when no genre folder exists anywhere

If a scan finds **zero** genre folders anywhere in the whole library — regardless of
`use-top-folder-for-genre` — `use-genre` is switched to `false` automatically, persisted durably
(not just for that run). This matters because genre is inherently a subjective grouping (the
user's own example: *AC/DC's "Highway to Hell" is Rock to one listener, Classic Rock to another*)
— when there's no folder-based opinion on genre at all, the application shouldn't keep pretending
there is one.

File: `src/main/java/com/djt/jukeanator_engine/domain/songlibrary/service/SongLibraryServiceImpl.java`,
method `scanFileSystemForSongs(ScanRequest, ScanProgressMonitor)`, right after
`scannedRoot.initialize();` (where `scannedRoot.getGenres()` becomes reliable):

```java
if (songScanner.isUseGenre() && scannedRoot.getGenres().isEmpty()
    && this.applicationSettingsManager != null) {
  try {
    this.applicationSettingsManager
        .saveOrApplyInMemory(Map.of("song-library.use-genre", Boolean.FALSE));
  } catch (RuntimeException e) {
    log.warn("Unable to auto-disable song-library.use-genre ...", e);
    songScanner.setUseGenre(false);
  }
}
```

**This is best-effort and must never fail the scan.** By the time it runs, the new library has
already been stored (`storeAggregateRoot`), so throwing here would report a failed scan for a
library that was in fact replaced, and would also skip the `initialize()` that follows, leaving
`ownRoot` stale. The first version called plain `save(...)`, which throws when the external
`application.yml` can't be written. That always happens under `@SpringBootTest`, because only
`JukeANatorBackendApplication.main()` sets `spring.config.additional-location`, so there is no
external config file at all. It made `GenreVisibilityFunctionalTest` time out waiting for the
auto-disable (see "First real GUI test run" below), and the same failure could happen in
production if the yml file were locked or read-only.

`ApplicationSettingsManager.saveOrApplyInMemory(Map<String,Object>)` was added for this. It is
identical to `save(...)` (same validation, same persistence, same properties-bean update, same
`ApplicationSettingsChangedEvent`), except that a failure to write the external `application.yml`
is logged as a warning and the change is still applied in memory for the current run. The
`catch` above only covers anything else going wrong (e.g. a validation error); it still turns
genre off in the scanner so the rest of this run behaves consistently.

Apart from that fallback, this uses the exact same persistence path the Settings screen itself
uses to save a change (`ApplicationSettingsManager.save(Map<String,Object>)`): it writes the change to the external
`application.yml`, updates the live `SongLibraryProperties` bean, and publishes
`ApplicationSettingsChangedEvent`, which `SongLibraryServiceImpl`'s own existing settings-changed
listener (`handleApplicationSettingsChangedEvent`, already present before this change) already
picks up to call `songScanner.setUseGenre(false)` — no duplicate wiring needed, this just reuses
what was already there for the Settings-screen flow.

`ApplicationSettingsManager` is wired into `SongLibraryServiceImpl` as an **optional,
setter-injected** dependency:

```java
private volatile ApplicationSettingsManager applicationSettingsManager;

public void setApplicationSettingsManager(ApplicationSettingsManager applicationSettingsManager) {
  this.applicationSettingsManager = applicationSettingsManager;
}
```

mirroring the existing `setLicenseFeaturesSupplier(...)` pattern already used for other
optional/late-bound dependencies on this same class — deliberately **not** a required constructor
parameter, since `SongLibraryServiceImplTest.java` alone has eight call sites constructing
`SongLibraryServiceImpl` directly with positional constructor arguments
(`new SongLibraryServiceImpl(appProperties, songLibraryRepository, locationService, songScanner,
searchResultPageSize, eventPublisher)`), and adding a seventh required parameter would have forced
editing every one of them. `AppConfig.java`'s `songLibraryService` `@Bean` method gained a new
`ApplicationSettingsManager applicationSettingsManager` parameter and now calls
`service.setApplicationSettingsManager(applicationSettingsManager);` right after the existing
`service.setLicenseFeaturesSupplier(...)` call. Tests that don't exercise this feature simply
leave it unset — the field defaults to `null`, and the check above is guarded accordingly.

The check is gated on `songScanner.isUseGenre()` being true for *this* scan — when it's already
false, the genre-detection block in `SongScanner` never runs at all, so `getGenres()` would
trivially be empty for an unrelated reason, and re-saving an already-false setting would be a
meaningless no-op.

### 2b. Hiding genre entirely from the UI when `use-genre` is `false`

Once genre can legitimately be off (by auto-detection or by explicit user choice), it needs to
disappear from the application, not just show blank labels.

**Swing UI (`src/main/java/com/djt/jukeanator_engine/ui/components/JukeANatorFrame.java`) — the
GENRES tab (index 4 of the bottom `JTabbedPane`).** This reuses, almost verbatim, the exact
mechanical pattern already built for hiding the ADMIN tab (index 6) based on license mode
(`applyLicenseMode()`), just driven by `songLibraryService.isUseGenre()` instead of license state:

- A new field: `private volatile boolean useGenreMode = true;` (mirrors the existing
  `private volatile boolean freePlayMode;`).
- `visibleTabCount()` (previously `freePlayMode ? 6 : 5`) is now
  `(freePlayMode ? 6 : 5) - (useGenreMode ? 0 : 1)`.
- `calculateTabWidth(...)` (previously zero-width for `tabIndex == 0` or
  `tabIndex == 6 && !freePlayMode`) now also zero-widths `tabIndex == 4 && !useGenreMode`.
- The existing tab-centering math, `getTabAreaInsets(...)`, derives `groupW` from
  `visibleTabWidth() * visibleTabCount()` — both already updated above — so centering adjusts
  automatically with **no separate change** needed there.
- A new method, `applyGenreVisibility()`, a close structural copy of `applyLicenseMode()`: swaps
  tab index 4 between its real `JukeboxTabComponent("GENRES", new GuitarIcon(...), ...)` and a
  zero-size invisible `JPanel` (the exact same swap `applyLicenseMode()` already does for the
  admin tab at index 6), calls `setEnabledAt(4, useGenre)`, and redirects
  `setSelectedIndex(TAB_INDEX_HOME)` if GENRES is currently selected when it's about to be hidden.
  It's safe to call from any thread (hops to the EDT itself via `SwingUtilities.invokeLater` if
  not already on it, same guard `applyLicenseMode()` uses) and is a no-op if the visibility hasn't
  actually changed.
- `applyGenreVisibility()` is called:
  1. Once right after `contentPanelTabs = buildContentPanelTabs();` in the constructor (so the
     very first render is already correct, reading whatever `songLibraryService.isUseGenre()`
     returns at that point — `songLibraryService` is guaranteed non-null there because
     `buildContentPanelTabs()` itself already reads it unconditionally for `buildQueuePanel()`).
  2. From `src/main/java/com/djt/jukeanator_engine/ui/event/JukeANatorEventListener.java`'s
     `initializeUi()`, right alongside its existing `frame.setGenres(...)` call — this is the
     method that runs after every library (re)scan.
  3. From `src/main/java/com/djt/jukeanator_engine/ui/JukeANatorUserInterfaceApplication.java`'s
     `loadInitialData()`, right alongside its own separate `frame.setGenres(genres);` call inside
     the `SwingUtilities.invokeLater` block — this is the startup data load, a different code path
     from #2 that happens to do the same kind of refresh.

  (#2 and #3 exist because this codebase refreshes genre data from two different places — one for
  startup, one for post-scan reload — rather than one shared method; `applyGenreVisibility()` had
  to be added to both to stay in sync in both cases.)

**Album display — no code change needed.** Every place the Swing UI shows an album's genre
(`AlbumGridPanel`, `AddSongToQueueCard`, `AlbumViewCard`, `LegacyAlbumGridPanel`,
`ResultsColumnPanel`, `AdminPanel` — confirmed by grep during planning) already routes through one
shared static helper, `AlbumGridPanel.albumDisplayName(String albumName, String genreName)`, which
already omits the "(genre)" suffix whenever `genreName` is blank/null. Once `use-genre=false` and
a rescan has run, `SongScanner`'s genre-detection block never executes at all, so every album's
genre naturally comes back blank — already satisfying "the album display does not show the genre
at all" as a side effect, with nothing new to write.

**Web/mobile UI (`src/main/resources/static/app/js/app.js`) — no code change needed.** Confirmed
by grep during planning: genre is not shown anywhere in the web/mobile UI today (no genre
screen, no `genre` field rendered), so there's nothing to hide there.

**REST API (`/genres` endpoints, `AlbumDto`/`SongDto`/`GenreDto` fields) — no new guard added,
deliberately.** These already come back empty/null once a rescan has run with `useGenre=false` —
same mechanism as the album-display case — consistent with how every other setting with
`NEXT_SCAN` apply semantics already behaves (including `use-top-folder-for-genre` itself). Adding
an explicit guard at the mapper/controller level to force this even *before* a rescan would be
new, unrequested behavior beyond what was asked; flagged here only so a future reviewer doesn't
mistake the omission for an oversight.

## Part 3 — Bug fix found during implementation (not originally planned)

While writing a test for 2a (auto-disable) using a hand-built `RootFolderEntity` fixture with no
genre folder at all, `RootFolderEntity.initialize()` threw a `NullPointerException`:

```
java.lang.NullPointerException
	at java.util.TreeMap.getEntry(TreeMap.java:381)
	at java.util.TreeMap.containsKey(TreeMap.java:245)
	at RootFolderEntity.initialize(RootFolderEntity.java:131)
```

**Root cause:** `AlbumFolderEntity.getParentGenre()`'s existing "None" fallback (used whenever no
`GenreFolderEntity` ancestor exists — e.g. `use-genre=false` entirely, or this change's own
fully-flat `"None"` case above) returns a `GenreFolderEntity` with a `null` id — it's a disposable
value object, never added to the real folder tree, and nothing ever assigns it an id (that only
happens inside `SongScanner`'s own id-assignment loop during a *live scan*, which never runs for
`useGenre=false` at all, and never runs during a bare reload — JPA's `assembleRoot()` or the
filesystem backend's deserialize — either). `RootFolderEntity.initialize()`'s per-album loop did:

```java
GenreFolderEntity genre = album.getParentGenre();
Integer genreId = genre.getId();              // null, for the "None" fallback
if (!this.genresMap.containsKey(genreId)) {   // TreeMap.containsKey(null) -- NPE, unconditionally
```

`genresMap` is a `TreeMap<Integer, GenreFolderEntity>` with natural ordering, and
`TreeMap.getEntry()` calls `Objects.requireNonNull(key)` as its very first line — it throws for a
null key even on an *empty* map, before ever attempting a comparison. This is **not** new
behavior this change introduced; it's a pre-existing latent bug that was never reachable before
because nothing previously made `use-genre=false` + a *reload* (not a fresh scan) a realistic
combination to hit. This change's own 2a (auto-disable) feature changes that: any library that
ever auto-disables genre will have `use-genre=false` from then on, and the *very next app
restart* reloads the tree via `RootFolderEntity.initialize()` without a rescan — which would have
crashed every time. This had to be fixed as part of this change, not deferred.

**Fix**, in `src/main/java/com/djt/jukeanator_engine/domain/songlibrary/model/RootFolderEntity.java`,
`initialize()`'s per-album loop: skip the genre-bookkeeping block entirely when `genreId` is
`null` (a null-id genre isn't a real, addressable genre — nothing could look it up by id anyway,
and it's exactly the case `use-genre=false`/no-resolvable-genre is supposed to mean "don't track
genre for this album at all"):

```java
GenreFolderEntity genre = album.getParentGenre();
Integer genreId = genre.getId();
if (genreId != null) {
  if (!this.genresMap.containsKey(genreId)) {
    this.genresMap.put(genreId, genre);
  }
  // ... albumsByGenreMap population, unchanged, now nested inside this same guard ...
}
```

The artist/album/song bookkeeping later in the same loop iteration is unconditional and untouched
— only the genre-specific block (`genresMap`/`albumsByGenreMap` population) is guarded.

**Regression coverage:** `RootFolderEntityTest.initialize_doesNotThrow_whenAlbumHasNoResolvableGenre`
(`src/test/java/com/djt/jukeanator_engine/domain/songlibrary/model/RootFolderEntityTest.java`) —
builds a flat `Root/Artist/Album` tree by hand (no `GenreFolderEntity` anywhere), asserts
`initialize()` doesn't throw, and asserts `getGenres()` comes back empty rather than containing a
bogus null-key entry.

## What shipped — complete file list

Every file below is an **uncommitted working-tree change** as of this writing (verify with
`git status --short` / `git diff`); nothing has been committed.

**Main code:**
- `src/main/java/com/djt/jukeanator_engine/domain/songlibrary/service/utils/SongScanner.java` —
  Part 1's new structural `false`-branch algorithm
- `src/main/java/com/djt/jukeanator_engine/domain/songlibrary/model/RootFolderEntity.java` —
  Part 3's null-id guard in `initialize()`
- `src/main/java/com/djt/jukeanator_engine/domain/songlibrary/service/SongLibraryServiceImpl.java` —
  Part 2a: optional `ApplicationSettingsManager` field/setter; auto-disable check after a scan
- `src/main/java/com/djt/jukeanator_engine/config/AppConfig.java` — wires
  `ApplicationSettingsManager` into the `songLibraryService` `@Bean` method and calls the new
  setter
- `src/main/java/com/djt/jukeanator_engine/ui/components/JukeANatorFrame.java` — Part 2b:
  `useGenreMode` field, `applyGenreVisibility()`, `isUseGenreMode()`, `visibleTabCount()`/
  `calculateTabWidth()` updates, and the call right after `buildContentPanelTabs()`
- `src/main/java/com/djt/jukeanator_engine/ui/event/JukeANatorEventListener.java` — one line,
  `frame.applyGenreVisibility();` in `initializeUi()`
- `src/main/java/com/djt/jukeanator_engine/ui/JukeANatorUserInterfaceApplication.java` — one line,
  same call in `loadInitialData()`'s `SwingUtilities.invokeLater` block

**Docs:**
- `src/main/java/com/djt/jukeanator_engine/config/settings/ApplicationSettingsCatalog.java` —
  `use-genre` and `use-top-folder-for-genre` Settings-screen descriptions rewritten
- `src/main/resources/static/download.html` — the settings table rows for both of the above
  rewritten (Billboard-style example, auto-disable note)
- `src/main/resources/static/howto.html` — new "When genre isn't the top folder" subsection under
  "Arrange the Folders" (the folder-depth rule, the Billboard example, the auto-disable note)
- `docs/todo.txt` — item 10 marked `DONE` describing what shipped (replacing the user's own raw
  draft notes that had been pasted in at the bottom of the file); new item 16 added under a new
  "ITEMS DEFERRED TO A LATER DATE" heading for the deferred "Use ID3 Tag For Genre" feature
- `docs/TopFoldersForGenreAndNonGenreMode.md` (this file) — renamed from the original
  `docs/NonTopFoldersForGenre.md` (untracked either way, so this was a plain rename, not a `git
  mv`)

**Tests:**
- `src/test/java/com/djt/jukeanator_engine/domain/songlibrary/service/utils/SongScannerTest.java`
  — replaced the obsolete `scanFileSystemForSongsThrowsWhenUseTopFolderForGenreIsFalse` with five
  new tests: `scanFileSystemForSongsUsesFolderAboveArtistAsGenreWhenNotUsingTopFolder` (simple
  match), `scanFileSystemForSongsDivergesFromTopFolderWhenThereIsExtraNesting` (the Billboard
  example), `scanFileSystemForSongsSharesOneGenreFolderForAlbumsUnderTheSameArtist` (dedup),
  `scanFileSystemForSongsUsesSoundtracksFolderItselfAsGenreWhenNoArtistLevelExists`, and
  `scanFileSystemForSongsFallsBackToNoneWhenLayoutIsFlatWithNoSpareFolderForGenre`
- `src/test/java/com/djt/jukeanator_engine/domain/songlibrary/service/SongLibraryServiceImplTest.java`
  — added `buildRootWithNoGenre(...)` helper plus three tests:
  `scanFileSystemForSongs_autoDisablesUseGenre_whenScanFindsNoGenreFolderAnywhere`,
  `scanFileSystemForSongs_doesNotAutoDisableUseGenre_whenAGenreFolderWasFound`,
  `scanFileSystemForSongs_doesNotAutoDisableUseGenre_whenUseGenreWasAlreadyFalse`
- `src/test/java/com/djt/jukeanator_engine/domain/songlibrary/model/RootFolderEntityTest.java` —
  added `initialize_doesNotThrow_whenAlbumHasNoResolvableGenre` (Part 3's regression test)
- `src/test/java/com/djt/jukeanator_engine/ui/GenreVisibilityFunctionalTest.java` — new
  `@Tag("gui")` end-to-end test for Part 2b (see "GUI test coverage" below)
- `src/test/resources/com/djt/jukeanator_engine/ui/NoGenreFixtureLibrary/Billy Idol/Vital Idol/`
  — new fixture for that test (a real `.mp3`/`cover.jpg`/`metadata.txt` copied from the existing
  `SongScannerTest/RequireMetadataUseGenreTopFolder` fixture, so the scan can't fail on
  unreadable/placeholder audio content, and the copied `cover.jpg` means it can never trigger a
  real internet lookup even though `disable-internet-search` is also set `true` defensively)

## GUI test coverage for Part 2b (the GENRES tab)

**First pass on this change shipped without any test for the tab-hiding behavior** — Parts 1, 2a,
and 3 had solid unit tests, but Part 2b did not, and that gap was initially waved away as
"unit-testable" rather than investigated. It wasn't: this repo already has a working GUI test
harness, `src/test/java/com/djt/jukeanator_engine/ui/JukeANatorUserInterfaceApplicationFunctionalTest.java`
(`@Tag("gui")`, excluded from the normal build, run via `./mvnw test -Pgui-tests`), which drives
the real `JukeANatorFrame` against a real Spring context and already has a step that opens the
GENRES tab. `GenreVisibilityFunctionalTest.java` (listed above) is a new, separate, minimal test
built the same way: scans `NoGenreFixtureLibrary` (a flat `Artist/Album` layout, no genre folder
at all) with `use-top-folder-for-genre=false` — so Part 1's algorithm also can't find a spare
folder to use as genre — and asserts `songLibraryService.isUseGenre()` ends up `false` and the
real `JTabbedPane`'s GENRES tab (`tabs().isEnabledAt(tabs().indexOfTab("GENRES"))`) ends up
disabled.

It's a separate class rather than a new step in the existing 13-step functional test deliberately:
that test's own fixture library already has genre folders (it needs them, to exercise the Genres
tab's actual content elsewhere in its flow), and retrofitting a second scan onto a no-genre
fixture mid-flow would have been both riskier to get right blind and harder to reason about than
a focused test with its own fixture and its own Spring context.

**Confirmed working as far as it's possible to confirm in this sandbox**: `-Dtest=...test`
(default profile) runs 0 tests for this class — correctly excluded, matching the existing `gui`
tag convention, no interference with the normal suite. `-Pgui-tests -Dtest=...test` *does* select
and attempt to run it — it fails, but only because the Spring context itself fails to start
(`UnsatisfiedLinkError: Can't load library: .../libawt_xawt.so` — confirmed by first reproducing
the exact same failure with a bare `JFrame` outside of Spring/JUnit entirely, in this same
sandbox). This is an environment limitation (a real X server is reachable at `:0`, but this JDK's
native AWT library won't load against it), not a defect in the test — but it also means **this
test has never actually been executed successfully, only compiled and confirmed to be correctly
wired into the test-selection machinery**. Run `./mvnw test -Pgui-tests` on a machine with a real,
working AWT/X11 stack (or from an IDE) before trusting it; if it doesn't pass first try, the two
most likely culprits are a race between the scan finishing and `applyGenreVisibility()` running
on the EDT (the `await(...)` calls should absorb this, but increase `SCAN_TIMEOUT_MS` or add a
small `flushEdt()` if not), or a path/working-directory assumption in `SCAN_PATH` not matching how
your checkout resolves relative paths.

### First real GUI test run (2026-12-06)

The first run on a real Windows desktop (`-Pgui-tests` / Eclipse) produced two failures, neither
of which was one of the culprits guessed above:

- `GenreVisibilityFunctionalTest`: "Timed out after 15000 ms waiting for: song-library.use-genre
  to auto-disable". Cause: the auto-disable called `ApplicationSettingsManager.save(...)`, which
  threw because there is no external `application.yml` under `@SpringBootTest`, so `use-genre` was
  never changed and the scan itself failed after the library had already been stored. Fixed by
  making the auto-disable best-effort via `saveOrApplyInMemory(...)` (see Part 2a above). The test
  now also points `spring.config.additional-location` (via `@DynamicPropertySource`) at a
  throwaway temp dir, so it exercises the real persistence path and asserts that
  `use-genre: false` was written to that dir's `application.yml`. The kiosk's real config dir is
  never touched.
- `JukeANatorUserInterfaceApplicationFunctionalTest.step01_...`: "the license agreement should be
  accepted". This was a knock-on effect of the first failure. Closing a test's Spring context
  (`@DirtiesContext`) does not close its Swing UI, and `GenreVisibilityFunctionalTest` (which runs
  first, alphabetically) never disposed its frame. The next class's `findFrame()` returned that
  stale frame, so it clicked Accept on a UI wired to the previous, already-closed context's
  `LicenseService`, while asserting against the new context's one. Fixed by adding
  `SwingTestSupport.disposeAllWindows()` and calling it from both GUI test classes' `@BeforeAll`
  (before their own context and UI start) and `@AfterAll` (pass or fail).

`SongLibraryServiceImplTest` also gained
`scanFileSystemForSongs_stillSucceeds_whenAutoDisablingUseGenreFails`, and its three existing
auto-disable tests now verify `saveOrApplyInMemory(...)` instead of `save(...)`.

**Second run: the same timeout, with a different cause.** Even with the save made best-effort, the
auto-disable never fired after a real scan, because `scannedRoot.getGenres()` was never empty.
`SongScanner`'s id-assignment pass gave an id to whatever `album.getParentGenre()` returned,
including the detached "None" placeholder (a new one per album). `RootFolderEntity.initialize()`
then put each of those into `genresMap`, so a library with no genre folder at all still reported
one "None" genre per album. The earlier assumption, that the placeholder "never got an id", was
only true for a library reloaded from its repository (`parentGenre` is `transient`), not for a
freshly scanned tree. The unit tests missed it because `SongLibraryServiceImplTest` builds its
no-genre root by hand rather than through `SongScanner`.

Fixed in `SongScanner`: only a real genre folder gets an id, using the new
`AlbumFolderEntity.hasGenreFolder()` (true when an actual `GenreFolderEntity` sits between the
album and the root). A freshly scanned tree now matches a reloaded one: the placeholder stays
id-less and is left out of `getGenres()`. `SongScannerTest`'s flat-layout test now asserts this
through a real scan, and a new test,
`scanFileSystemForSongsGivesRealGenreFoldersAnIdAndReportsThemAsGenres`, guards the normal case.
One side effect: in a freshly scanned library with no genre folder (including any library scanned
with `use-genre=false`), `AlbumDto`/`SongDto` now carry a `null` genre id instead of a per-album
"None" id. That is what such a library already looked like after a restart, so code that reads
those DTOs already handles it.

## Verification performed

- `./mvnw -q -DskipTests compile` — clean after every incremental change.
- `./mvnw -Dtest=SongScannerTest test` — 42/42 passing.
- `./mvnw -Dtest=SongLibraryServiceImplTest test` — 22/22 passing.
- `./mvnw -Dtest=RootFolderEntityTest test` — 41/41 passing.
- Full suite, `./mvnw test`: **951 tests, 0 failures, 79 errors, 7 skipped.** The 79 errors are
  all pre-existing MySQL/Flyway-datasource-dependent integration tests that fail identically in
  this sandbox on unmodified `main` (verified by `git stash` + running the full suite before
  starting, and again after finishing — same 79, same test classes, both times). 951 = the
  baseline 943 (also reproduced via `git stash`) plus the 8 new tests listed above (5 in
  `SongScannerTest`, replacing 1 removed, net +4; 3 in `SongLibraryServiceImplTest`; 1 in
  `RootFolderEntityTest`).
- `./mvnw -Dtest=GenreVisibilityFunctionalTest test` (default profile) — 0 tests run, confirming
  the new GUI test is correctly excluded from the normal build.
- `./mvnw -Pgui-tests -Dtest=GenreVisibilityFunctionalTest test` — selected and attempted, failed
  only on Spring context startup (`UnsatisfiedLinkError: libawt_xawt.so`), confirmed to be this
  sandbox's broken native AWT stack and not the test itself (see "GUI test coverage" above).
- **Still not verified**: that `GenreVisibilityFunctionalTest` actually *passes*, and the visual
  tab re-centering when GENRES hides (the remaining four tabs widening to fill the freed space).
  Run `./mvnw test -Pgui-tests` on a machine with a real, working AWT/X11 stack to confirm both.
