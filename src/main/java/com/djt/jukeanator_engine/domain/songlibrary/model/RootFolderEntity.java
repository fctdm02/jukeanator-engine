package com.djt.jukeanator_engine.domain.songlibrary.model;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.djt.jukeanator_engine.domain.common.exception.EntityDoesNotExistException;
import com.djt.jukeanator_engine.domain.common.utils.FileSystemHelper;
import com.djt.jukeanator_engine.domain.location.model.LocationEntity;
import com.djt.jukeanator_engine.domain.songlibrary.exception.SongLibraryServiceException;

public class RootFolderEntity extends FolderEntity {

  private static final Logger log = LoggerFactory.getLogger(RootFolderEntity.class);
  
  private static final long serialVersionUID = 3L;


  // Used to read/write CDStats file
  public static final String CD_STATS = "CDStats.TXT";
  private static final String CD_STATS_BACKUP = "CDStats_backup.TXT";
  private static final FileSystemHelper fileSystemHelper = new FileSystemHelper();

  // Not persisted by either repository -- reconstructed uniformly by SongLibraryServiceImpl right
  // after any repository load, regardless of backend (filesystem or JPA). See LocationEntity's
  // symmetric transient locationSongLibraryRoot field.
  private transient LocationEntity parentLocation;
  private Set<ArtistFromSongEntity> artistsFromSongs = new TreeSet<ArtistFromSongEntity>();

  private transient Map<Integer, GenreFolderEntity> genresMap;
  private transient Map<GenreFolderEntity, Set<AlbumFolderEntity>> albumsByGenreMap;
  private transient Map<String, ArtistFolderEntity> artistsMap;
  private transient Map<String, ArtistFromSongEntity> artistsFromSongsMap;
  private transient Map<Integer, AlbumFolderEntity> albumsMap;
  private transient Map<String, SongFileEntity> songsMap;

  // Videos and karaoke are kept apart from the music above, so that nothing that lists, searches,
  // counts or picks music ever meets them. Only the media* methods, and the lookups by id and by
  // path, reach these. Empty in a library with no "Videos" or "Karaoke" genre folder.
  private transient Map<Integer, GenreFolderEntity> mediaGenresMap;
  private transient Map<String, ArtistFromSongEntity> mediaArtistsMap;
  private transient Map<Integer, AlbumFolderEntity> mediaAlbumsMap;
  private transient Map<String, SongFileEntity> mediaSongsMap;

  // Used to load playlists into the queue
  private transient Map<String, SongFileEntity> songsByPath;

  /** The artist name of a song whose file name has none. */
  public static final String UNKNOWN_ARTIST = "Unknown";

  public RootFolderEntity(String rootPath) {
    super(null, rootPath);
  }

  public void initialize() {

    this.genresMap = new TreeMap<>();
    this.albumsByGenreMap = new TreeMap<>();
    this.artistsMap = new TreeMap<>();
    this.albumsMap = new TreeMap<>();
    this.songsMap = new TreeMap<>();
    this.songsByPath = null;

    List<AlbumFolderEntity> allAlbums = new ArrayList<>();
    List<AlbumFolderEntity> mediaAlbums = new ArrayList<>();
    for (AlbumFolderEntity album : getAllAlbums()) {
      (album.isVideoOrKaraoke() ? mediaAlbums : allAlbums).add(album);
    }
    initializeMedia(mediaAlbums);

    // Derive artistsFromSongs from the currently-loaded songs' embedded artist names when nothing
    // has populated it yet -- e.g. a tree just reloaded from SongLibraryRepositoryJpaImpl, which
    // never persists ArtistFromSongEntity rows at all (there's no single natural parent for one:
    // it can span albums under different real parents, and one album can carry multiple different
    // embedded-artist credits). A real scan already populates this via SongScanner well before
    // initialize() runs, so this is a no-op there. Each derived artist's id is the negated minimum
    // id among its songs -- deterministic, and guaranteed never to collide with a real
    // (always-positive) persisted id, since this artist is itself never written to song_library as
    // its own row.
    if (this.artistsFromSongs.isEmpty()) {

      if (this.artistsFromSongsMap == null) {
        this.artistsFromSongsMap = new TreeMap<>();
      }

      Map<String, ArtistFromSongEntity> derivedByName = new TreeMap<>();
      Map<String, Integer> minSongIdByName = new TreeMap<>();

      for (AlbumFolderEntity album : allAlbums) {
        for (SongFileEntity song : album.getChildSongs()) {

          String songArtistName = song.getArtistName();
          if (songArtistName == null || songArtistName.isBlank()) {
            continue;
          }

          Integer songId = song.getId();
          Integer currentMin = minSongIdByName.get(songArtistName);
          if (currentMin == null || songId.compareTo(currentMin) < 0) {
            minSongIdByName.put(songArtistName, songId);
          }

          ArtistFromSongEntity artistFromSong = derivedByName.get(songArtistName);
          if (artistFromSong == null) {
            artistFromSong = new ArtistFromSongEntity(this, songArtistName);
            derivedByName.put(songArtistName, artistFromSong);
          }
          artistFromSong.addAlbum(album);
        }
      }

      for (Map.Entry<String, ArtistFromSongEntity> entry : derivedByName.entrySet()) {
        ArtistFromSongEntity artistFromSong = entry.getValue();
        artistFromSong.setId(-minSongIdByName.get(entry.getKey()));
        this.artistsFromSongs.add(artistFromSong);
        this.artistsFromSongsMap.put(entry.getKey(), artistFromSong);
      }
    }

    // Iterate over artistsFromSongs and add to artistsMap
    for (ArtistFromSongEntity artistFromSong : this.artistsFromSongs) {

      String artistName = artistFromSong.getName();
      if (!this.artistsMap.containsKey(artistName)) {
        this.artistsMap.put(artistName, artistFromSong);
      }
    }

    for (AlbumFolderEntity album : allAlbums) {

      GenreFolderEntity genre = album.getParentGenre();
      Integer genreId = genre.getId();
      // A null id means this album has no resolvable genre at all (AlbumFolderEntity's "None"
      // fallback, e.g. song-library.use-genre=false, or a use-top-folder-for-genre=false layout
      // with no spare folder for genre -- see docs/TopFoldersForGenreAndNonGenreMode.md): that
      // placeholder is never given an id, not even by SongScanner's id-assignment pass (which only
      // ids real genre folders -- see AlbumFolderEntity.hasGenreFolder()), so it isn't a
      // real, addressable genre and must be skipped here -- genresMap is a TreeMap and rejects a
      // null key outright (NullPointerException), and there's nothing stable to look it up by
      // anyway.
      if (genreId != null) {

        if (!this.genresMap.containsKey(genreId)) {
          this.genresMap.put(genreId, genre);
        }

        Set<AlbumFolderEntity> genreAlbums = null;
        if (!this.albumsByGenreMap.containsKey(genre)) {
          // TreeSet (natural-identity ordering), not HashSet -- equals()/hashCode() now depend on
          // getPersistentIdentity(), which walks up to parentLocation, and that isn't wired yet at
          // this point (initialize() runs as part of/immediately after a repository load, before
          // SongLibraryServiceImpl gets a chance to set it -- see RootFolderEntity's field javadoc).
          genreAlbums = new TreeSet<>();
          genreAlbums.add(album);
          this.albumsByGenreMap.put(genre, genreAlbums);
        } else {
          genreAlbums = this.albumsByGenreMap.get(genre);
          if (!genreAlbums.contains(album)) {
            genreAlbums.add(album);
          }
        }
      }

      // For compilation albums, the song artist's will
      // be in this collection, so there's no need to
      // add the "Compilations" artist itself, as any of these
      // albums will be retrievable via the song artist.
      ArtistFolderEntity artist = album.getParentArtist();
      String artistName = artist.getName();
      if (!artistName.equals("Compilations")) {

        if (!this.artistsMap.containsKey(artistName)) {
          this.artistsMap.put(artistName, artist);
        }
      }

      Integer albumId = album.getId();
      if (!this.albumsMap.containsKey(albumId)) {
        this.albumsMap.put(albumId, album);
      }

      for (SongFileEntity song : album.getChildSongs()) {
        this.songsMap.put(buildSongKey(albumId, song.getId()), song);
      }
    }
  }
  
  /** Fills the video and karaoke maps; see their declaration for why they are separate. */
  private void initializeMedia(List<AlbumFolderEntity> mediaAlbums) {

    this.mediaGenresMap = new TreeMap<>();
    this.mediaArtistsMap = new TreeMap<>();
    this.mediaAlbumsMap = new TreeMap<>();
    this.mediaSongsMap = new TreeMap<>();

    Map<String, Integer> minSongIdByArtist = new HashMap<>();
    for (AlbumFolderEntity album : mediaAlbums) {

      GenreFolderEntity genre = album.getParentGenre();
      if (genre.getId() != null) {
        this.mediaGenresMap.putIfAbsent(genre.getId(), genre);
        this.albumsByGenreMap.computeIfAbsent(genre, k -> new TreeSet<>()).add(album);
      }
      this.mediaAlbumsMap.put(album.getId(), album);

      for (SongFileEntity song : album.getChildSongs()) {

        this.mediaSongsMap.put(buildSongKey(album.getId(), song.getId()), song);

        String artistName = song.getArtistName();
        if (artistName == null || artistName.isBlank() || artistName.equals(UNKNOWN_ARTIST)) {
          continue;
        }
        this.mediaArtistsMap
            .computeIfAbsent(artistName, name -> new ArtistFromSongEntity(this, name))
            .addCreditedSong(song);
        minSongIdByArtist.merge(artistName, song.getId(), Math::min);
      }
    }

    // As for the artists derived in initialize(): never persisted, and a negated song id cannot
    // collide with the id of anything else.
    this.mediaArtistsMap.forEach((name, artist) -> artist.setId(-minSongIdByArtist.get(name)));
  }

  public String getLocationName() {
    return getParentLocation().getName();
  }

  public LocationEntity getParentLocation() {
    return this.parentLocation;
  }

  public void setParentLocation(LocationEntity parentLocation) {
    this.parentLocation = parentLocation;
  }

  // Root has no parentFolder (see getParentFolder() below), so it seeds the composite key from
  // parentLocation instead -- LocationEntity keeps a plain scalar persistentIdentity (it isn't
  // itself an AbstractAssociativeEntity), so it's wrapped into a single-entry map here.
  @Override
  public Map<String, Integer> getPersistentIdentity() {

    Map<String, Integer> persistentIdentity = new HashMap<>();
    persistentIdentity.put("location_id", getParentLocation().getPersistentIdentity());
    persistentIdentity.put("id", getId());
    return persistentIdentity;
  }

  public String getRootPath() {
    return getName();
  }

  public void setRootPath(String rootPath) {
    this.setName(rootPath);
  }

  public ArtistFromSongEntity getArtistFromSong(String songArtistName) {

    if (this.artistsFromSongsMap == null) {
      this.artistsFromSongsMap = new TreeMap<>();
    }

    return this.artistsFromSongsMap.get(songArtistName);
  }

  public ArtistFromSongEntity addArtistFromSong(ArtistFromSongEntity artistFromSong) {

    this.artistsFromSongs.add(artistFromSong);
    return this.artistsFromSongsMap.put(artistFromSong.getName(), artistFromSong);
  }

  public Collection<ArtistFromSongEntity> getArtistsFromSongs() {
    return this.artistsFromSongs;
  }

  public Set<FolderEntity> pruneNonAlbumContainingChildFolders() {

    Set<FolderEntity> foldersToPrune = new TreeSet<>();

    for (FolderEntity childFolder : getChildFolders()) {
      if (childFolder.getChildFolders().isEmpty()
          && childFolder instanceof AlbumFolderEntity == false) {

        System.out.println("Pruning candidate: " + childFolder.getName());
        foldersToPrune.add(childFolder);
      } else {
        childFolder.pruneNonAlbumContainingChildFolders(foldersToPrune);
      }
    }

    if (!foldersToPrune.isEmpty()) {
      for (FolderEntity folderToPrune : foldersToPrune) {

        System.out.println("Pruning: " + folderToPrune.getNaturalIdentity());
        FolderEntity parentFolder = folderToPrune.getParentFolder();
        while (parentFolder != null && folderToPrune.getChildFolders().isEmpty()) {

          boolean removed = parentFolder.removeChild(folderToPrune);
          if (!removed) {
            System.err.println("Could not remove: " + folderToPrune.getName());
          }

          folderToPrune = parentFolder;
          if (parentFolder instanceof RootFolderEntity == false) {
            parentFolder = parentFolder.getParentFolder();
          } else {
            parentFolder = null;
          }
        }
      }
    }

    return foldersToPrune;
  }

  /**
   * Trims a freshly scanned (not yet initialized) tree to a license capacity: albums are kept in
   * {@link #getAllAlbums()} order until {@code maxAlbums} is reached or the next album would take
   * the song total past {@code maxSongs}; the rest are removed, together with any folders and
   * song-embedded artists left empty.
   *
   * @param maxAlbums most albums to keep, or null for no limit
   * @param maxSongs most songs to keep, or null for no limit
   * @return the number of albums removed
   */
  public int truncateToCapacity(Integer maxAlbums, Integer maxSongs) {

    if (maxAlbums == null && maxSongs == null) {
      return 0;
    }

    List<AlbumFolderEntity> allAlbums = getAllAlbums();
    List<AlbumFolderEntity> toRemove = new ArrayList<>();
    int keptAlbums = 0;
    int keptSongs = 0;
    boolean full = false;
    for (AlbumFolderEntity album : allAlbums) {
      int songCount = album.getChildSongs().size();
      if (!full && (maxAlbums == null || keptAlbums < maxAlbums)
          && (maxSongs == null || keptSongs + songCount <= maxSongs)) {
        keptAlbums++;
        keptSongs += songCount;
      } else {
        // Once one album does not fit, stop: keeps the import a simple prefix of the scan.
        full = true;
        toRemove.add(album);
      }
    }

    if (toRemove.isEmpty()) {
      return 0;
    }

    for (AlbumFolderEntity album : toRemove) {
      FolderEntity parent = album.getParentFolder();
      if (parent != null) {
        parent.removeChild(album);
      }
    }

    Set<AlbumFolderEntity> removed = new TreeSet<>(toRemove);
    java.util.Iterator<ArtistFromSongEntity> it = this.artistsFromSongs.iterator();
    while (it.hasNext()) {
      ArtistFromSongEntity artistFromSong = it.next();
      for (AlbumFolderEntity album : removed) {
        artistFromSong.removeAlbum(album);
      }
      if (artistFromSong.hasNoAlbums()) {
        it.remove();
        if (this.artistsFromSongsMap != null) {
          this.artistsFromSongsMap.remove(artistFromSong.getName());
        }
      }
    }

    pruneNonAlbumContainingChildFolders();
    return toRemove.size();
  }

  public List<AlbumFolderEntity> getAllAlbums() {

    Set<AlbumFolderEntity> allAlbums = new TreeSet<>();

    for (FolderEntity childFolder : getChildFolders()) {
      if (childFolder instanceof AlbumFolderEntity) {
        allAlbums.add((AlbumFolderEntity) childFolder);
      } else {
        childFolder.getAllAlbums(allAlbums);
      }
    }

    ArrayList<AlbumFolderEntity> list = new ArrayList<>();
    list.addAll(allAlbums);
    return list;
  }

  @Override
  public FolderEntity getParentFolder() {
    throw new IllegalStateException("getParentFolder() cannot be called on the Root");
  }

  public Collection<GenreFolderEntity> getGenres() {
    return genresMap.values();
  }

  public Collection<AlbumFolderEntity> getAlbumsForGenre(Integer genreId) {
    GenreFolderEntity genre = genresMap.get(genreId);
    if (genre == null) {
      genre = mediaGenresMap.get(genreId);
    }
    return genre == null ? null : albumsByGenreMap.get(genre);
  }

  public Collection<ArtistFolderEntity> getArtists() {

    Map<String, ArtistFolderEntity> uniqueArtists = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

    for (ArtistFolderEntity artist : artistsMap.values()) {

      String artistName = artist.getName();
      ArtistFolderEntity existing = uniqueArtists.get(artistName);

      if (existing == null) {
        uniqueArtists.put(artistName, artist);
        continue;
      }

      // Prefer ArtistFromSongEntity over ArtistFolderEntity
      if (existing instanceof ArtistFromSongEntity == false
          && artist instanceof ArtistFromSongEntity) {

        uniqueArtists.put(artistName, artist);
      }
    }

    return uniqueArtists.values();
  }

  public Collection<AlbumFolderEntity> getAlbums() {
    return albumsMap.values();
  }

  public Collection<SongFileEntity> getSongs() {
    return songsMap.values();
  }

  // ── Videos and karaoke ──────────────────────────────────────────────────

  /** The "Videos" and "Karaoke" genres, those of the two that have songs. */
  public Collection<GenreFolderEntity> getMediaGenres() {
    return mediaGenresMap.values();
  }

  /** The artists credited in the file names of videos and karaoke songs. */
  public Collection<ArtistFromSongEntity> getMediaArtists() {
    return mediaArtistsMap.values();
  }

  public Collection<AlbumFolderEntity> getMediaAlbums() {
    return mediaAlbumsMap.values();
  }

  public Collection<SongFileEntity> getMediaSongs() {
    return mediaSongsMap.values();
  }

  /** @return the artist, or null; an artist who also has music is a different entity there */
  public ArtistFromSongEntity getMediaArtist(String artistName) {
    return mediaArtistsMap == null || artistName == null ? null : mediaArtistsMap.get(artistName);
  }

  /** Every song: music, videos and karaoke. For play counts and path lookups only. */
  private Collection<SongFileEntity> getSongsOfEveryType() {

    if (this.mediaSongsMap.isEmpty()) {
      return this.songsMap.values();
    }
    List<SongFileEntity> songs =
        new ArrayList<>(this.songsMap.size() + this.mediaSongsMap.size());
    songs.addAll(this.songsMap.values());
    songs.addAll(this.mediaSongsMap.values());
    return songs;
  }

  public void resetSongStatistics() {
    if (this.songsMap == null) {
      initialize();
    }
    for (SongFileEntity song : getSongsOfEveryType()) {
      song.setNumPlays(0);
    }
  }

  public GenreFolderEntity getGenreById(Integer id) throws EntityDoesNotExistException {
    GenreFolderEntity entity = genresMap.get(id);
    if (entity == null) {
      entity = mediaGenresMap.get(id);
    }
    if (entity != null) {
      return entity;
    }
    throw new EntityDoesNotExistException("Genre with id: [" + id + "] not found.");
  }

  public ArtistFolderEntity getArtistByName(String artistName) throws EntityDoesNotExistException {
    ArtistFolderEntity entity = artistsMap.get(artistName);
    if (entity != null) {
      return entity;
    }
    throw new EntityDoesNotExistException("Artist with name: [" + artistName + "] not found.");
  }

  public ArtistFolderEntity getArtistById(Integer artistId) throws EntityDoesNotExistException {
    for (ArtistFolderEntity artist : artistsMap.values()) {
      if (artistId.equals(artist.getId())) {
        return artist;
      }
    }
    for (ArtistFromSongEntity artist : mediaArtistsMap.values()) {
      if (artistId.equals(artist.getId())) {
        return artist;
      }
    }
    throw new EntityDoesNotExistException("Artist with id: [" + artistId + "] not found.");
  }

  public ArtistFolderEntity getArtistByAlbumId(Integer albumId) throws EntityDoesNotExistException {
    AlbumFolderEntity album = getAlbumById(albumId);
    String artistName = album.getParentArtist().getName();
    if ("Compilations".equals(artistName)) {
      throw new EntityDoesNotExistException(
          "Album " + albumId + " belongs to Compilations; use song artist lookup instead.");
    }
    ArtistFolderEntity canonical = artistsMap.get(artistName);
    if (canonical != null) {
      return canonical;
    }
    throw new EntityDoesNotExistException(
        "Artist with name: [" + artistName + "] not found in artistsMap.");
  }

  public AlbumFolderEntity getAlbumById(Integer id) throws EntityDoesNotExistException {
    AlbumFolderEntity entity = albumsMap.get(id);
    if (entity == null) {
      entity = mediaAlbumsMap.get(id);
    }
    if (entity != null) {
      return entity;
    }
    throw new EntityDoesNotExistException("Album with id: [" + id + "] not found.");
  }

  public SongFileEntity getSongById(Integer albumId, Integer songId)
      throws EntityDoesNotExistException {

    String songKey = buildSongKey(albumId, songId);
    SongFileEntity entity = songsMap.get(songKey);
    if (entity == null) {
      entity = mediaSongsMap.get(songKey);
    }
    if (entity != null) {
      return entity;
    }
    throw new EntityDoesNotExistException(
        "Song with songId: [" + songId + "] and albumId: [" + albumId + "] not found.");
  }

  private String buildSongKey(Integer albumId, Integer songId) {

    return albumId.toString() + "__" + songId.toString();
  }

  public SongFileEntity getSongByPath(String songPathName) throws EntityDoesNotExistException {

    if (songsByPath == null) {
      initializeSongsByPath();
    }

    SongFileEntity entity = songsByPath.get(songPathName.replace(":\\\\", ":\\"));
    if (entity != null) {
      return entity;
    }
    throw new EntityDoesNotExistException("Song with path: [" + songPathName + "] not found.");
  }

  private void initializeSongsByPath() {

    this.songsByPath = new HashMap<>();
    for (SongFileEntity song : getSongsOfEveryType()) {
      String songPathName = song.getNaturalIdentity().replace(":\\\\", ":\\");
      if (songPathName != null && !this.songsByPath.containsKey(songPathName)) {
        this.songsByPath.put(songPathName, song);
      }
    }
  }

  // CD STATS RELATED
  public int restoreSongStatisticsForRootPath(String dataDir, String rootPath) {

    String cdStatsPathName = dataDir + File.separator + RootFolderEntity.CD_STATS;

    int numRestored = 0;
    if (fileSystemHelper.exists(cdStatsPathName)) {
      numRestored = restoreSongStatisticsForFile(rootPath, cdStatsPathName);
    } else {
      System.err.println("CD stats file does not exist: " + cdStatsPathName);
    }

    if (numRestored == 0) {

      numRestored = restoreSongStatisticsForFile(rootPath,
          dataDir + File.separator + RootFolderEntity.CD_STATS_BACKUP);
    }
    return numRestored;
  }

  public int restoreSongStatisticsForFile(String rootPath, String filename) {

    if (!fileSystemHelper.exists(filename)) {
      System.err.println("CD stats file does not exist: " + filename);
      return 0;
    }

    if (this.songsMap == null) {
      initialize();
    }

    // Two indexes: the full (absolute) path, for a stats file written by this same install, and the
    // path relative to the root folder, so a stats file carried over from another machine (e.g. a
    // legacy Windows install under C:\Music being restored on Linux under /home/.../Music/X) still
    // matches as long as the genre/artist/album/song layout beneath the root is the same.
    Map<String, SongFileEntity> songsByPath = new HashMap<>();
    Map<String, SongFileEntity> songsByRelativePath = new HashMap<>();
    String normalizedRoot = rootPath == null ? "" : normalizeStatsPath(rootPath);
    for (SongFileEntity song : getSongsOfEveryType()) {

      String normalizedSongPath = normalizeStatsPath(song.getNaturalIdentity());
      songsByPath.put(normalizedSongPath, song);

      String relativePath = normalizedSongPath;
      if (!normalizedRoot.isEmpty() && normalizedSongPath.startsWith(normalizedRoot + "/")) {
        relativePath = normalizedSongPath.substring(normalizedRoot.length() + 1);
      }
      songsByRelativePath.putIfAbsent(relativePath, song);
    }

    // NEW FORMAT
    // <numPlays> <songPath>
    //
    // OLD FORMAT
    // <numPlays> <ignored> <ignored> <songPath>
    int restoredCount = 0;
    int relocatedCount = 0;
    int unmatchedCount = 0;
    try {
      List<String> lines = fileSystemHelper.readNonBlankLines(filename);

      for (String rawLine : lines) {

        String line = rawLine.trim();
        if (line.isEmpty()) {
          continue;
        }

        try {

          Matcher matcher = CD_STATS_LINE_PATTERN.matcher(line);
          if (!matcher.matches()) {
            log.warn("Could not parse CD stats line: {}", line);
            continue;
          }

          int numPlays = Integer.parseInt(matcher.group(1));
          if (numPlays <= 0) {
            continue;
          }

          String songPath = matcher.group(2).trim();
          String normalizedSongPath = normalizeStatsPath(songPath);
          SongFileEntity song = songsByPath.get(normalizedSongPath);
          if (song == null) {
            song = findSongByRelativeSuffix(normalizedSongPath, songsByRelativePath);
            if (song != null) {
              relocatedCount++;
            }
          }

          if (song != null) {
            song.setNumPlays(numPlays);
            restoredCount++;
          } else {
            unmatchedCount++;
            log.debug("Could not find song for CD stats path: {}", songPath);
          }

        } catch (NumberFormatException e) {
          log.warn("Could not parse num plays from line: {}", line);
        } catch (Exception e) {
          log.warn("Could not restore song stats from line: {}", line, e);
        }
      }
      log.info(
          "Restored num plays for {} songs from {} ({} matched by path relative to root [{}]; "
              + "{} lines with plays had no matching song).",
          restoredCount, filename, relocatedCount, rootPath, unmatchedCount);

    } catch (IOException e) {
      throw new SongLibraryServiceException(
          "Failed to restore song num plays from CD Stats file: " + filename, e);
    }

    return restoredCount;
  }

  // <numPlays> [<n> <n>] <songPath> -- the legacy format has two extra numeric columns. The song
  // path is always absolute ("/..." or "C:\..."), so it never starts with a bare number.
  private static final Pattern CD_STATS_LINE_PATTERN =
      Pattern.compile("^(\\d+)\\s+(?:-?\\d+\\s+){0,2}(\\S.*)$");

  // A relative match must include at least the album folder and the file name, so a bare file name
  // such as "01 - intro.mp3" can never be credited to the wrong album.
  private static final int MIN_RELATIVE_PATH_SEGMENTS = 2;

  /**
   * Normalizes a song path for comparison across operating systems: backslashes become forward
   * slashes, doubled separators collapse, trailing separators are dropped, and case is ignored.
   * Also used to match playlist file paths written on another machine.
   */
  public static String normalizeStatsPath(String path) {

    if (path == null) {
      return "";
    }
    String normalized = path.trim().replace('\\', '/').replaceAll("/{2,}", "/");
    while (normalized.length() > 1 && normalized.endsWith("/")) {
      normalized = normalized.substring(0, normalized.length() - 1);
    }
    return normalized.toLowerCase(Locale.ROOT);
  }

  /**
   * Finds a song whose path relative to this root equals the longest possible trailing portion of
   * the given (normalized) stats-file path. Trying the longest suffix first means that for
   * "c:/music/rock/van halen/album/song.mp3" the candidates are, in order,
   * "music/rock/van halen/album/song.mp3", "rock/van halen/album/song.mp3",
   * "van halen/album/song.mp3", "album/song.mp3" -- so it works whether the old root was
   * "C:\Music" or "C:\Music\Rock", without needing to know the old root.
   */
  public static SongFileEntity findSongByRelativeSuffix(String normalizedPath,
      Map<String, SongFileEntity> songsByRelativePath) {

    String[] segments = normalizedPath.split("/");
    for (int start = 0; start <= segments.length - MIN_RELATIVE_PATH_SEGMENTS; start++) {

      String candidate =
          String.join("/", Arrays.copyOfRange(segments, start, segments.length));
      SongFileEntity song = songsByRelativePath.get(candidate);
      if (song != null) {
        return song;
      }
    }
    return null;
  }

  /**
   * Writes every song's play count to {@code CDStats.TXT}. The counts already in the file for songs
   * that are in the music folder but not in the library (their genre is ignored) are kept, so that
   * they return with the song.
   */
  public void storeSongStatistics(String dataDir) {
    storeSongStatistics(dataDir, true);
  }

  /** @param keepAbsent whether to keep the play counts of songs that are not in the library */
  public void storeSongStatistics(String dataDir, boolean keepAbsent) {

    String cdStatsPathName = dataDir + File.separator + RootFolderEntity.CD_STATS;

    // An empty library (e.g. a first-run scan) has no counts to save. Writing anyway would replace
    // an existing CDStats.TXT -- such as one carried over from a legacy install -- with an empty
    // file just before the scan restores play counts from it.
    if (this.songsMap == null || (this.songsMap.isEmpty() && this.mediaSongsMap.isEmpty())) {
      log.info("No songs in the library; leaving {} unchanged", cdStatsPathName);
      return;
    }

    List<SongFileEntity> songs = new ArrayList<>(getSongsOfEveryType());

    songs.sort(
        Comparator.comparing(SongFileEntity::getNaturalIdentity, String.CASE_INSENSITIVE_ORDER));

    List<String> lines = new ArrayList<>();
    for (SongFileEntity song : songs) {

      String songPath = song.getNaturalIdentity();
      if (songPath == null || songPath.isBlank()) {
        continue;
      }

      lines.add(song.getNumPlays() + " " + songPath);
    }

    try {
      if (keepAbsent && fileSystemHelper.exists(cdStatsPathName)) {
        lines.addAll(absentSongStatistics(cdStatsPathName));
      }
      fileSystemHelper.writeLines(cdStatsPathName, lines);
      log.info("Stored num plays for {} songs to {}", songs.size(), cdStatsPathName);
    } catch (IOException e) {
      throw new SongLibraryServiceException(
          "Failed to store song num plays to CD Stats file: " + cdStatsPathName, e);
    }
  }

  /** The lines with plays for songs that exist in the music folder but are not in the library. */
  private List<String> absentSongStatistics(String cdStatsPathName) throws IOException {

    if (this.getRootPath() == null || this.getRootPath().isBlank()) {
      return List.of();
    }
    Set<String> songPaths = new HashSet<>();
    for (SongFileEntity song : getSongsOfEveryType()) {
      songPaths.add(normalizeStatsPath(song.getNaturalIdentity()));
    }
    String rootPrefix = normalizeStatsPath(this.getRootPath()) + "/";
    List<String> kept = new ArrayList<>();
    for (String line : fileSystemHelper.readNonBlankLines(cdStatsPathName)) {
      Matcher matcher = CD_STATS_LINE_PATTERN.matcher(line.trim());
      if (matcher.matches() && !matcher.group(1).matches("0+")) {
        String songPath = matcher.group(2).trim();
        String normalizedPath = normalizeStatsPath(songPath);
        if (normalizedPath.startsWith(rootPrefix) && !songPaths.contains(normalizedPath)
            && new File(songPath).isFile()) {
          kept.add(matcher.group(1) + " " + songPath);
        }
      }
    }
    return kept;
  }
}
