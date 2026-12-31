package com.djt.jukeanator_engine.domain.songlibrary.service.utils;

import static java.util.Objects.requireNonNull;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import com.djt.jukeanator_engine.domain.common.exception.EntityAlreadyExistsException;
import com.djt.jukeanator_engine.domain.songlibrary.dto.AlbumMetadataDto;
import com.djt.jukeanator_engine.domain.songlibrary.exception.SongLibraryServiceException;
import com.djt.jukeanator_engine.domain.songlibrary.model.AlbumFolderEntity;
import com.djt.jukeanator_engine.domain.songlibrary.model.ArtistFolderEntity;
import com.djt.jukeanator_engine.domain.songlibrary.model.ArtistFromSongEntity;
import com.djt.jukeanator_engine.domain.songlibrary.model.FolderEntity;
import com.djt.jukeanator_engine.domain.songlibrary.model.GenreFolderEntity;
import com.djt.jukeanator_engine.domain.songlibrary.model.IgnoredFolders;
import com.djt.jukeanator_engine.domain.songlibrary.model.MediaType;
import com.djt.jukeanator_engine.domain.songlibrary.model.RootFolderEntity;
import com.djt.jukeanator_engine.domain.songlibrary.model.SongFileEntity;
import com.djt.jukeanator_engine.domain.songlibrary.service.ScanProgressMonitor;
import com.djt.jukeanator_engine.domain.songlibrary.service.ScanProgressMonitor.Phase;
import com.djt.jukeanator_engine.domain.songlibrary.service.ScanProgressMonitor.Progress;
import com.djt.jukeanator_engine.domain.videokaraoke.MediaFilenameParser;
import com.djt.jukeanator_engine.domain.videokaraoke.ParsedMediaName;

/**
 * @author tmyers
 */
public final class SongScanner {

  private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(SongScanner.class);

  /** A folder holding a file of this name is skipped, along with everything below it. */
  public static final String IGNORE_MARKER_FILENAME = IgnoredFolders.MARKER_FILENAME;

  private RootFolderEntity rootFolder;
  // Volatile: changeable from the Settings screen (taking effect on the next scan).
  private volatile boolean requiresMetadata;
  private volatile boolean disableInternetSearch;
  private volatile boolean useGenre;
  private volatile boolean useTopFolderForGenre;
  private volatile Set<String> acceptedSongFileExtensions;

  // Whether the "Videos" and "Karaoke" folders are scanned at all; asked at the start of each scan.
  private volatile BooleanSupplier videoKaraokeEnabled = () -> false;
  private volatile Set<String> acceptedVideoFileExtensions = Set.of();
  private boolean scanVideoKaraoke;

  private DiscogsClientWrapper discogsClientWrapper;
  private MusicBrainzClientWrapper musicBrainzClientWrapper;
  private JAudioTaggerClient jAudioTaggerClient;
  private CoverArtDownloader coverArtDownloader;
  
  // Single counter shared across every folder/file type for one scan, so ids are unique for the
  // whole location (not just within a type) -- see AbstractLibraryEntity.getPersistentIdentity(),
  // whose composite key relies on this. 1-based; reset at the top of each scan.
  private int nextId = 1;

  // Per-scan progress reporting / stop / cancel; reset at the top of each scan.
  private ScanProgressMonitor monitor = new ScanProgressMonitor();
  private int albumsFound;
  private int songsFound;

  public SongScanner(DiscogsClientWrapper discogsClientWrapper,
      MusicBrainzClientWrapper musicBrainzClientWrapper, JAudioTaggerClient jAudioTaggerClient,
      CoverArtDownloader coverArtDownloader, boolean requiresMetadata,
      boolean disableInternetSearch, boolean useGenre, boolean useTopFolderForGenre,
      Set<String> acceptedSongFileExtensions) {
    requireNonNull(discogsClientWrapper, "discogsClientWrapper cannot be null");
    requireNonNull(musicBrainzClientWrapper, "musicBrainzClientWrapper cannot be null");
    requireNonNull(jAudioTaggerClient, "jAudioTaggerClient cannot be null");
    requireNonNull(coverArtDownloader, "coverArtDownloader cannot be null");
    requireNonNull(acceptedSongFileExtensions, "acceptedSongFileExtensions cannot be null");
    this.discogsClientWrapper = discogsClientWrapper;
    this.musicBrainzClientWrapper = musicBrainzClientWrapper;
    this.jAudioTaggerClient = jAudioTaggerClient;
    this.coverArtDownloader = coverArtDownloader;
    this.requiresMetadata = requiresMetadata;
    this.disableInternetSearch = disableInternetSearch;
    this.useGenre = useGenre;
    this.useTopFolderForGenre = useTopFolderForGenre;
    this.acceptedSongFileExtensions = acceptedSongFileExtensions;
    if (this.acceptedSongFileExtensions.isEmpty()) {
      throw new IllegalStateException("Accepted File Extensions cannot be empty.");
    }
  }

  /** Whether genres are in use (the {@code song-library.use-genre} setting). */
  public boolean isUseGenre() {
    return useGenre;
  }

  public boolean isUseTopFolderForGenre() {
    return useTopFolderForGenre;
  }

  public Set<String> getAcceptedSongFileExtensions() {
    return this.acceptedSongFileExtensions;
  }

  // ── Settings-screen setters: each takes effect on the next scan ─────────────

  public void setRequiresMetadata(boolean requiresMetadata) {
    this.requiresMetadata = requiresMetadata;
  }

  public void setDisableInternetSearch(boolean disableInternetSearch) {
    this.disableInternetSearch = disableInternetSearch;
  }

  public void setUseGenre(boolean useGenre) {
    this.useGenre = useGenre;
  }

  public void setUseTopFolderForGenre(boolean useTopFolderForGenre) {
    this.useTopFolderForGenre = useTopFolderForGenre;
  }

  public void setAcceptedSongFileExtensions(Set<String> acceptedSongFileExtensions) {
    requireNonNull(acceptedSongFileExtensions, "acceptedSongFileExtensions cannot be null");
    if (acceptedSongFileExtensions.isEmpty()) {
      throw new IllegalArgumentException("Accepted File Extensions cannot be empty.");
    }
    this.acceptedSongFileExtensions = Set.copyOf(acceptedSongFileExtensions);
  }

  public void setAcceptedVideoFileExtensions(Set<String> acceptedVideoFileExtensions) {
    this.acceptedVideoFileExtensions =
        acceptedVideoFileExtensions == null ? Set.of() : Set.copyOf(acceptedVideoFileExtensions);
  }

  /** Left unset, the "Videos" and "Karaoke" folders are skipped. */
  public void setVideoKaraokeEnabled(BooleanSupplier videoKaraokeEnabled) {
    this.videoKaraokeEnabled = requireNonNull(videoKaraokeEnabled);
  }

  public DiscogsClientWrapper getDiscogsClientWrapper() {
    return discogsClientWrapper;
  }

  public RootFolderEntity scanFileSystemForSongs(String rootPath) throws IOException {
    return scanFileSystemForSongs(rootPath, new ScanProgressMonitor());
  }

  /**
   * @param monitor receives progress updates, and is polled for stop/cancel requests -- see
   *        {@link ScanProgressMonitor} for what each one does
   * @throws com.djt.jukeanator_engine.domain.songlibrary.exception.SongScanCancelledException if
   *         the monitor's cancel was requested mid-scan
   */
  public RootFolderEntity scanFileSystemForSongs(String rootPath, ScanProgressMonitor monitor)
      throws IOException {

    requireNonNull(monitor, "monitor cannot be null");
    this.monitor = monitor;
    albumsFound = 0;
    songsFound = 0;

    nextId = 1;

    if (rootPath != null) {
      rootPath = rootPath.strip();
    }
    File file = new File(rootPath).getCanonicalFile();

    String rootName = file.getAbsolutePath();

    rootFolder = new RootFolderEntity(rootName);
    rootFolder.setId(nextId++);

    scanVideoKaraoke = useGenre && videoKaraokeEnabled.getAsBoolean();
    process(rootFolder, MediaType.AUDIO);

    // Prune all children that do not contain AlbumFolders
    rootFolder.pruneNonAlbumContainingChildFolders();

    List<AlbumFolderEntity> albums = rootFolder.getAllAlbums();
    for (AlbumFolderEntity album : albums) {

      // Its genre folder was made in process(), and none of the folders between are artists.
      if (album.isVideoOrKaraoke()) {
        continue;
      }

      // A historical quirk is that for "Soundtracks", there is no Artist level, as it
      // was originally assumed all albums would be compilations
      FolderEntity parentFolder = album.getParentFolder();
      if (!parentFolder.getName().equalsIgnoreCase("Soundtracks")
          && parentFolder instanceof ArtistFolderEntity == false
          && parentFolder instanceof RootFolderEntity == false) {

        parentFolder.getParentFolder().convertChildFolderToArtistFolder(parentFolder);
      }

      if (useGenre) {

        RootFolderEntity rootFolder = null;
        FolderEntity folderToConvertToGenreFolder = null;

        if (useTopFolderForGenre) {

          while (parentFolder instanceof RootFolderEntity == false) {

            folderToConvertToGenreFolder = parentFolder;
            parentFolder = parentFolder.getParentFolder();

            if (parentFolder instanceof RootFolderEntity) {
              rootFolder = (RootFolderEntity) parentFolder;
            }
          }

          if (folderToConvertToGenreFolder instanceof GenreFolderEntity == false) {
            rootFolder.convertChildFolderToGenreFolder(folderToConvertToGenreFolder);
          }

        } else {

          // No top-level genre folder is assumed to exist -- genre is instead the folder one
          // level ABOVE whatever folder is recognized as the Artist (not all the way up to the
          // scan root). These coincide in the normal 3-level Root\Genre\Artist\Album layout, but
          // diverge when there's extra nesting -- see docs/TopFoldersForGenreAndNonGenreMode.md for the
          // "Billboard\60s\Compilations\Album" example this is meant to handle. Re-query the
          // album's parent fresh (rather than reusing the `parentFolder` local above) since the
          // Soundtracks/Artist conversion just above may have replaced it with a new object.
          FolderEntity artistLevelFolder = album.getParentFolder();
          folderToConvertToGenreFolder = artistLevelFolder.getParentFolder();

          if (folderToConvertToGenreFolder instanceof RootFolderEntity
              && artistLevelFolder instanceof ArtistFolderEntity == false) {

            // No folder exists between the artist-level folder and the root at all, and the
            // artist-level folder itself was never claimed as a real Artist (the "Soundtracks"
            // exemption) -- it's free to become the genre instead, matching what
            // useTopFolderForGenre=true already does for this same shallow layout.
            folderToConvertToGenreFolder = artistLevelFolder;
          }

          if (folderToConvertToGenreFolder instanceof RootFolderEntity == false
              && folderToConvertToGenreFolder instanceof GenreFolderEntity == false) {

            folderToConvertToGenreFolder.getParentFolder()
                .convertChildFolderToGenreFolder(folderToConvertToGenreFolder);
          }
          // else: a flat Root/Artist/Album layout with no spare folder for genre at all -- this
          // album's genre is left unresolved, falling back to AlbumFolderEntity.getParentGenre()'s
          // existing "None" default.
        }
      }
    }

    // See if any album needs to have cover art, record label, release
    // date or explicit lyrics metadata retrieved from Discogs
    for (int i = 0; i < albums.size(); i++) {

      AlbumFolderEntity album = albums.get(i);

      monitor.throwIfCancelled();
      monitor.report(new Progress(Phase.PROCESSING, albums.size(), songsFound, i,
          album.getParentFolder().getName() + " - " + album.getName()));

      // Once a stop is requested, the remaining albums are still kept, but only get the cheap
      // in-memory processing below (ids, filename parsing, legacy metadata) -- the per-song tag
      // reads and the internet lookups are what make a large scan take hours.
      boolean skipSlowLookups = monitor.isStopRequested();

      album.setId(nextId++);

      // Only a real genre folder gets an id. The detached "None" placeholder that
      // getParentGenre() falls back to (use-genre=false, or a flat Artist/Album layout with no
      // spare folder for genre) must stay id-less: RootFolderEntity.initialize() skips id-less
      // genres, which keeps "None" out of getGenres() -- otherwise a library with no genre folder
      // at all would still report one "None" genre per album, and the scan's no-genre-folder
      // auto-disable of song-library.use-genre would never trigger. This also matches what a
      // library reloaded from its repository already looks like (parentGenre is transient there).
      GenreFolderEntity genre = album.getParentGenre();
      if (genre != null && genre.getId() == null && album.hasGenreFolder()) {
        genre.setId(nextId++);
      }

      if (album.isVideoOrKaraoke()) {
        processVideoOrKaraokeAlbum(album, skipSlowLookups);
        continue;
      }

      ArtistFolderEntity artist = album.getParentArtist();
      if (artist != null && artist.getId() == null) {
        artist.setId(nextId++);
      }

      String albumPath = album.getNaturalIdentity();
      String coverArtPath = albumPath + File.separator + AlbumFolderEntity.COVER_ART_FILENAME;

      boolean hasValidCoverArt = album.hasValidCoverArt();
      boolean hasValidMetadata = album.hasValidMetadata();

      // A legacy ".metadata" file from the prior version of the application takes priority
      // over metadata.txt when present -- migrate it in before deciding what (if anything)
      // still needs to be looked up from tags or the internet. This runs regardless of
      // requiresMetadata so that HasExplicit is always loaded from a legacy file; otherwise an
      // explicit album could go unflagged and be allowed to play when it should be forbidden.
      if (album.applyLegacyMetadataIfPresent()) {
        hasValidMetadata = album.hasValidMetadata();
      }

      // Cover art and metadata files written into the album folder only cache what was found
      // (tags, internet lookups); a read-only folder (e.g. a NAS share mounted without write
      // access) must not fail the whole scan. After the first failed write to this folder, skip
      // the remaining ones -- they would fail the same way.
      boolean albumFolderWritable = true;

      // First, see if we can retrieve any of this information from tags embedded in the song file
      List<SongFileEntity> songList = album.getChildSongs();
      for (int j = 0; j < songList.size(); j++) {

        SongFileEntity song = songList.get(j);

        String songPathname = song.getNaturalIdentity();
        String songFilename = song.getName();
        song.setId(nextId++);

        String songArtistName = SongFileEntity.extractArtistName(songFilename);
        if (songArtistName != null && !songArtistName.trim().isBlank()) {
          song.setArtistName(stripNonPrintableCharacters(songArtistName));
        }

        // Group by song.getArtistName() -- the already-stripped value just set above -- rather
        // than the raw songArtistName. A hidden non-printable character surviving only in the
        // raw name would otherwise name this ArtistFromSongEntity differently from the clean
        // name a JPA reload re-derives from the persisted (stripped) song.artistName column,
        // producing a false structural mismatch between the two trees.
        String groupingArtistName = song.getArtistName();
        ArtistFromSongEntity artistFromSong = rootFolder.getArtistFromSong(groupingArtistName);
        if (artistFromSong == null) {
          artistFromSong = new ArtistFromSongEntity(rootFolder, groupingArtistName);
          artistFromSong.setId(nextId++);
          artistFromSong.addAlbum(album);
          rootFolder.addArtistFromSong(artistFromSong);
        } else {
          artistFromSong.addAlbum(album);
        }

        String songName = SongFileEntity.extractSongName(songFilename);
        if (songName != null && !songName.trim().isBlank()) {
          song.setSongName(stripNonPrintableCharacters(songName));
        }

        Integer trackNumber = SongFileEntity.extractTrackNumber(songFilename);
        if (trackNumber != null && trackNumber.intValue() > 0) {
          song.setTrackNumber(trackNumber);
        } else {
          song.setTrackNumber(Integer.valueOf(j + 1));
        }

        if (!hasValidCoverArt && !skipSlowLookups && albumFolderWritable) {

          albumFolderWritable = tryAlbumFolderWrite(albumPath,
              () -> this.jAudioTaggerClient.extractCoverArt(coverArtPath, songPathname));
          hasValidCoverArt = album.hasValidCoverArt();
        }

        if (requiresMetadata && !hasValidMetadata && !skipSlowLookups) {

          Map<String, String> tags = this.jAudioTaggerClient.getTags(songPathname);
          if (tags != null && !tags.isEmpty()) {

            String recordLabel = tags.get(JAudioTaggerClient.RECORD_LABEL);
            String releaseDate = tags.get(JAudioTaggerClient.RELEASE_DATE);

            boolean isEmpty = false;
            if (releaseDate == null || releaseDate.isBlank()) {
              isEmpty = true;
            }
            
            AlbumMetadataDto metadata =
                new AlbumMetadataDto("", "", recordLabel, releaseDate, "", "", false, isEmpty);

            if (!metadata.isEmpty()) {

              // Kept in memory for this scan even if the file cannot be written.
              if (albumFolderWritable) {
                albumFolderWritable = tryAlbumFolderWrite(albumPath,
                    () -> album.getMetaData().writeMetadataToFileSystem(metadata));
              } else {
                album.getMetaData().setMetadata(metadata);
              }
              hasValidMetadata = album.hasValidMetadata();
            }

            songArtistName = tags.get(JAudioTaggerClient.ARTIST_NAME);
            if (songArtistName != null && !songArtistName.trim().isBlank()) {
              song.setArtistName(stripNonPrintableCharacters(songArtistName));
            }

            songName = tags.get(JAudioTaggerClient.SONG_NAME);
            if (songName != null && !songName.trim().isBlank()) {
              song.setSongName(stripNonPrintableCharacters(songName));
            }
          }
        }
      }

      // Execute the post-processing track correction and compilation analysis
      album.postProcessSongs();

      if (!disableInternetSearch && !skipSlowLookups && !monitor.isSkipInternetLookups()
          && (!hasValidCoverArt || (requiresMetadata && !hasValidMetadata))) {

        List<AlbumMetadataDto> albumMetadataResults =
            tryInternetMetadataSearch(albumPath, album);

        if (!hasValidCoverArt && !albumMetadataResults.isEmpty() && albumFolderWritable) {

          AlbumMetadataDto albumMetadataResult = albumMetadataResults.get(0);
          String coverArtUrl = albumMetadataResult.coverArtUrl();
          albumFolderWritable = tryAlbumFolderWrite(albumPath,
              () -> downloadCoverArt(coverArtPath, coverArtUrl));
        }

        if (!hasValidMetadata && !albumMetadataResults.isEmpty()) {

          AlbumMetadataDto albumMetadataResult = albumMetadataResults.get(0);
          if (albumFolderWritable) {
            albumFolderWritable = tryAlbumFolderWrite(albumPath,
                () -> album.getMetaData().writeMetadataToFileSystem(albumMetadataResult));
          } else {
            album.getMetaData().setMetadata(albumMetadataResult);
          }
        }
      }

    }

    monitor.throwIfCancelled();
    monitor.report(new Progress(Phase.PROCESSING, albums.size(), songsFound, albums.size(), ""));

    return rootFolder;
  }

  /**
   * Artist, title and track come from the file name only: the files are not opened, and nothing is
   * looked up on the internet, where a karaoke disc or a folder of videos would not be found.
   */
  private void processVideoOrKaraokeAlbum(AlbumFolderEntity album, boolean skipLegacyMetadata) {

    // The legacy file can mark the album explicit. Once migrated, metadata.txt is the one that is
    // kept up to date, so the legacy one is read only once.
    if (!skipLegacyMetadata && !new File(album.getMetaData().getNaturalIdentity()).exists()) {
      album.applyLegacyMetadataIfPresent();
    }

    int position = 1;
    for (SongFileEntity song : album.getChildSongs()) {
      song.setId(nextId++);
      ParsedMediaName parsed = MediaFilenameParser.parse(song.getMediaType(), song.getName());
      song.setArtistName(parsed.artistName());
      song.setSongName(parsed.title());
      // The disc's own number is kept even when the disc is not complete.
      song.setTrackNumber(parsed.trackNumber() != null && parsed.trackNumber() > 0
          ? parsed.trackNumber() : Integer.valueOf(position));
      position++;
    }
  }

  /**
   * Runs a write of cover art or metadata into an album folder. A failure (typically no write
   * permission on the folder) is logged and the scan carries on without the cached file.
   *
   * @return false if the write failed, so the caller can skip further writes to that folder
   */
  private static boolean tryAlbumFolderWrite(String albumPath, Runnable write) {
    try {
      write.run();
      return true;
    } catch (SongLibraryServiceException e) {
      Throwable cause = e.getCause() != null ? e.getCause() : e;
      log.warn("Could not write cover art / metadata into album folder [{}]; continuing the scan "
          + "without it: {}", albumPath, cause.toString());
      return false;
    }
  }

  public void downloadCoverArt(String coverArtPath, String coverArtUrl) {
    this.coverArtDownloader.downloadCoverArt(coverArtPath, coverArtUrl);
  }

  /**
   * Runs an internet metadata lookup for one album. A failure (the provider down, rate-limited,
   * etc.) is logged and the scan carries on without that album's lookup, the same way
   * tryAlbumFolderWrite does for a failed write.
   */
  private List<AlbumMetadataDto> tryInternetMetadataSearch(String albumPath, AlbumFolderEntity album) {
    try {
      return searchInternetForAlbumMetadata(album);
    } catch (RuntimeException e) {
      log.warn("Could not look up metadata online for album [{}]; continuing the scan without it: {}",
          albumPath, e.toString());
      return List.of();
    }
  }

  public List<AlbumMetadataDto> searchInternetForAlbumMetadata(AlbumFolderEntity album) {
    return searchInternetForAlbumMetadata(album.getParentFolder().getName(), album.getName(), 3);
  }

  public List<AlbumMetadataDto> searchInternetForAlbumMetadata(String artistName, String albumName,
      int limit) {

    List<AlbumMetadataDto> albumMetadataResults = this.musicBrainzClientWrapper
        .searchForAlbumMetadata(artistName, albumName, this.useGenre, limit);

    if ((albumMetadataResults == null || albumMetadataResults.isEmpty())
        && this.discogsClientWrapper.hasValidApiKey()) {

      albumMetadataResults =
          this.discogsClientWrapper.searchForAlbumMetadata(artistName, albumName, limit);
    }

    return albumMetadataResults;
  }

  /** @param mediaType what the files at and below this folder are */
  private void process(FolderEntity parentFolder, MediaType mediaType) {

    monitor.throwIfCancelled();

    List<String> songFilenames = new ArrayList<>();
    File parentFile = new File(parentFolder.getNaturalIdentity());

    // IGNORE ENTIRE SUBTREE IF ignore.me EXISTS
    File ignoreMarker = new File(parentFile, IGNORE_MARKER_FILENAME);
    if (ignoreMarker.exists() && ignoreMarker.isFile()) {
      System.out
          .println("Ignoring folder subtree due to ignore.me: " + parentFile.getAbsolutePath());
      return;
    }

    File[] children = parentFile.listFiles();
    Set<String> karaokeLyricsNames =
        mediaType == MediaType.KARAOKE ? namesWithExtension(children, ".cdg") : Set.of();

    if (children != null) {
      for (File child : children) {
        boolean isHidden = child.isHidden();

        if (!isHidden && child.isDirectory()) {

          // On stop, descend no further, but keep collecting this folder's own song files so an
          // album folder that also has subfolders is never kept with only some of its songs.
          if (monitor.isStopRequested()) {
            continue;
          }

          try {
            // SKIP CHILD DIRECTORY IF IT CONTAINS ignore.me
            File childIgnoreMarker = new File(child, IGNORE_MARKER_FILENAME);
            if (childIgnoreMarker.exists() && childIgnoreMarker.isFile()) {
              System.out
                  .println("Ignoring folder subtree due to ignore.me: " + child.getAbsolutePath());
              continue;
            }

            MediaType childMediaType = parentFolder instanceof RootFolderEntity && useGenre
                ? MediaType.forTopFolder(child.getName()) : mediaType;
            if (childMediaType.hasPicture() && !scanVideoKaraoke) {
              log.info("Skipping [{}]: videos and karaoke need player type video-vlc and a"
                  + " Professional license", child);
              continue;
            }

            // The top folder is the genre here whatever use-top-folder-for-genre says.
            FolderEntity childFolder =
                childMediaType.hasPicture() && parentFolder instanceof RootFolderEntity
                    ? new GenreFolderEntity(parentFolder, child.getName())
                    : new FolderEntity(parentFolder, child.getName());
            childFolder.setId(nextId++);
            parentFolder.addChildFolder(childFolder);
            process(childFolder, childMediaType);

          } catch (EntityAlreadyExistsException eaee) {
            throw new SongLibraryServiceException(eaee.getMessage(), eaee);
          }

        } else if (parentFolder instanceof RootFolderEntity == false && !isHidden && child.isFile()
            && isAccepted(child, mediaType, karaokeLyricsNames)) {

          songFilenames.add(child.getName());
        }
      }
    } else {
      System.err.println("parentFile.listFiles() was null for: " + parentFile.getAbsolutePath());
    }

    if (mediaType.hasPicture() && !songFilenames.isEmpty()) {

      if (parentFolder instanceof GenreFolderEntity) {
        log.warn("{} file(s) directly in [{}] were not added: put them in a folder there, which"
            + " becomes their album", songFilenames.size(), parentFile);
        songFilenames.clear();
      } else if (!parentFolder.getAllAlbumsBelow().isEmpty()) {
        log.warn("{} file(s) directly in [{}] were not added, because folders inside it are albums:"
            + " put them in a folder of their own", songFilenames.size(), parentFile);
        songFilenames.clear();
      }
    }

    if (!songFilenames.isEmpty()) {
      parentFolder.getParentFolder().convertChildFolderToAlbumFolder(parentFolder, songFilenames,
          mediaType);
      albumsFound++;
      songsFound += songFilenames.size();
    }

    monitor.report(new Progress(Phase.DISCOVERING, albumsFound, songsFound, 0,
        parentFile.getAbsolutePath()));
  }

  private boolean isAccepted(File file, MediaType mediaType, Set<String> karaokeLyricsNames) {

    String extension = getFileExtension(file);
    return switch (mediaType) {
      case AUDIO -> this.acceptedSongFileExtensions.contains(extension);
      case VIDEO -> this.acceptedVideoFileExtensions.contains(extension);
      case KARAOKE -> extension.equals(".zip")
          || (extension.equals(".mp3") && karaokeLyricsNames.contains(nameWithoutExtension(file)))
          || this.acceptedVideoFileExtensions.contains(extension);
    };
  }

  private Set<String> namesWithExtension(File[] files, String extension) {
    Set<String> names = new HashSet<>();
    if (files != null) {
      for (File file : files) {
        if (getFileExtension(file).equals(extension)) {
          names.add(nameWithoutExtension(file));
        }
      }
    }
    return names;
  }

  private static String nameWithoutExtension(File file) {
    String name = file.getName().toLowerCase();
    int dot = name.lastIndexOf('.');
    return dot > 0 ? name.substring(0, dot) : name;
  }

  private String getFileExtension(File file) {
    if (file == null) {
      return "";
    }
    String extension = "";
    String filename = file.getName().toLowerCase();
    int index = filename.lastIndexOf('.');
    if (index > 0) {
      extension = filename.substring(index);
    }
    return extension;
  }

  private String stripNonPrintableCharacters(String input) {
    if (input == null) {
      return "";
    }
    return input.replaceAll("[\\p{Cc}\\p{Cf}\\p{Co}\\p{Cn}]", "").strip();
  }
}
