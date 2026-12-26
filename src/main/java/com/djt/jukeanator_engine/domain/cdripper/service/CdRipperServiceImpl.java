package com.djt.jukeanator_engine.domain.cdripper.service;

import static java.util.Objects.requireNonNull;
import java.io.File;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.djt.jukeanator_engine.domain.cdripper.drive.CdDrives;
import com.djt.jukeanator_engine.domain.cdripper.dto.AddRippedAlbumRequest;
import com.djt.jukeanator_engine.domain.cdripper.dto.AddRippedAlbumResult;
import com.djt.jukeanator_engine.domain.cdripper.dto.AlbumLocationDto;
import com.djt.jukeanator_engine.domain.cdripper.dto.RippedTrackDto;
import com.djt.jukeanator_engine.domain.cdripper.exception.CdRipperException;
import com.djt.jukeanator_engine.domain.cdripper.model.DiscToc;
import com.djt.jukeanator_engine.domain.cdripper.model.TocTrack;
import com.djt.jukeanator_engine.domain.cdripper.service.utils.LibraryNames;
import com.djt.jukeanator_engine.domain.cdripper.service.utils.Mp3TrackEncoder;
import com.djt.jukeanator_engine.domain.songlibrary.config.SongLibraryProperties;
import com.djt.jukeanator_engine.domain.songlibrary.dto.DiscReleaseDto;
import com.djt.jukeanator_engine.domain.songlibrary.model.AlbumFolderEntity;
import com.djt.jukeanator_engine.domain.songlibrary.model.AlbumMetaDataFileEntity;
import com.djt.jukeanator_engine.domain.songlibrary.model.GenreFolderEntity;
import com.djt.jukeanator_engine.domain.songlibrary.model.IgnoredFolders;
import com.djt.jukeanator_engine.domain.songlibrary.model.RootFolderEntity;
import com.djt.jukeanator_engine.domain.songlibrary.service.ScanProgressMonitor;
import com.djt.jukeanator_engine.domain.songlibrary.service.SongLibraryService;
import com.djt.jukeanator_engine.domain.songlibrary.service.utils.CoverArtDownloader;
import com.djt.jukeanator_engine.domain.songlibrary.service.utils.JAudioTaggerClient;
import com.djt.jukeanator_engine.domain.songlibrary.service.utils.MusicBrainzClientWrapper;
import com.djt.jukeanator_engine.domain.songlibrary.service.utils.SongScanner;

/** See {@link CdRipperService}. */
public class CdRipperServiceImpl implements CdRipperService {

  private static final Logger log = LoggerFactory.getLogger(CdRipperServiceImpl.class);

  private static final String WORK_FOLDER_NAME = "cd-rip";
  private static final String STAGING_PREFIX = ".cd-rip-";
  private static final int MAX_SEARCH_RESULTS = 5;
  /** Tries per sector once a normal read has failed (scratched or dirty disc). */
  private static final int SECTOR_READ_ATTEMPTS = 8;
  private static final long RETRY_PAUSE_MILLIS = 100;

  private final Path workRoot;
  private final CdDrives cdDrives;
  private final SongLibraryService songLibraryService;
  private final SongLibraryProperties songLibraryProperties;
  private final MusicBrainzClientWrapper musicBrainzClient;
  private final CoverArtDownloader coverArtDownloader;
  private final JAudioTaggerClient tagger;

  public CdRipperServiceImpl(String dataDir, CdDrives cdDrives,
      SongLibraryService songLibraryService, SongLibraryProperties songLibraryProperties,
      MusicBrainzClientWrapper musicBrainzClient, CoverArtDownloader coverArtDownloader,
      JAudioTaggerClient tagger) {
    this.workRoot = Path.of(requireNonNull(dataDir, "dataDir cannot be null"), WORK_FOLDER_NAME);
    this.cdDrives = requireNonNull(cdDrives, "cdDrives cannot be null");
    this.songLibraryService =
        requireNonNull(songLibraryService, "songLibraryService cannot be null");
    this.songLibraryProperties =
        requireNonNull(songLibraryProperties, "songLibraryProperties cannot be null");
    this.musicBrainzClient = requireNonNull(musicBrainzClient, "musicBrainzClient cannot be null");
    this.coverArtDownloader =
        requireNonNull(coverArtDownloader, "coverArtDownloader cannot be null");
    this.tagger = requireNonNull(tagger, "tagger cannot be null");
  }

  // ── Drive ───────────────────────────────────────────────────────────────

  @Override
  public List<String> listDrives() {
    return cdDrives.listDrives();
  }

  @Override
  public DiscToc readToc(String drive) {

    DiscToc toc = cdDrives.readToc(drive);
    if (toc.audioTracks().isEmpty()) {
      throw new CdRipperException("The disc in " + drive + " is not an audio CD.");
    }
    return toc;
  }

  @Override
  public void eject(String drive) {
    cdDrives.eject(drive);
  }

  // ── Identification ──────────────────────────────────────────────────────

  @Override
  public List<DiscReleaseDto> lookupDisc(DiscToc toc) {
    return online(() -> musicBrainzClient.lookupByDisc(toc.discId(), toc.musicBrainzToc(),
        trackSeconds(toc)));
  }

  @Override
  public List<DiscReleaseDto> searchReleases(String artistName, String albumName, DiscToc toc) {
    return online(() -> musicBrainzClient.searchReleasesWithTracks(artistName, albumName,
        trackSeconds(toc), MAX_SEARCH_RESULTS));
  }

  private static List<Integer> trackSeconds(DiscToc toc) {
    return toc.audioTracks().stream().map(TocTrack::lengthSeconds).toList();
  }

  private static <T> T online(Supplier<T> lookup) {
    try {
      return lookup.get();
    } catch (RuntimeException e) {
      log.warn("MusicBrainz lookup failed", e);
      throw new CdRipperException("MusicBrainz could not be reached. Check the internet "
          + "connection, or enter the names by hand.", e);
    }
  }

  // ── Work folder ─────────────────────────────────────────────────────────

  @Override
  public String createWorkFolder() {

    try {
      if (Files.isDirectory(workRoot)) {
        try (Stream<Path> leftovers = Files.list(workRoot)) {
          leftovers.forEach(CdRipperServiceImpl::deleteTree);
        }
      }
      return Files.createDirectories(workRoot.resolve(UUID.randomUUID().toString())).toString();
    } catch (IOException e) {
      throw new CdRipperException("Could not create a work folder in " + workRoot + ": "
          + e.getMessage(), e);
    }
  }

  @Override
  public void deleteWorkFolder(String workFolder) {
    deleteTree(requireWorkFolder(workFolder));
  }

  @Override
  public String coverArtPath(String workFolder) {
    return requireWorkFolder(workFolder).resolve(AlbumFolderEntity.COVER_ART_FILENAME).toString();
  }

  @Override
  public void downloadCoverArt(String workFolder, String coverArtUrl) {

    Path coverArt = Path.of(coverArtPath(workFolder));
    Path download = coverArt.resolveSibling("download.jpg");
    try {
      // Downloaded beside the current cover first, so a failure does not lose it.
      coverArtDownloader.downloadCoverArt(download.toString(), coverArtUrl);
      Files.move(download, coverArt, StandardCopyOption.REPLACE_EXISTING);
    } catch (Exception e) {
      deleteQuietly(download);
      throw new CdRipperException("The cover art could not be downloaded. Try again, or "
          + "choose another cover on the Album Info tab. " + e.getMessage(), e);
    }
  }

  /** Only ever touch folders this service created. */
  private Path requireWorkFolder(String workFolder) {

    Path folder = Path.of(workFolder).toAbsolutePath().normalize();
    if (!workRoot.toAbsolutePath().normalize().equals(folder.getParent())) {
      throw new CdRipperException("Not a CD work folder: " + workFolder);
    }
    return folder;
  }

  private static Path trackFile(Path workFolder, int discTrackNumber) {
    return workFolder.resolve(String.format("track-%02d.mp3", discTrackNumber));
  }

  // ── Ripping ─────────────────────────────────────────────────────────────

  @Override
  public void ripTrack(String drive, DiscToc expectedToc, int trackNumber, String workFolder,
      RipMonitor monitor) {

    TocTrack track = expectedToc.audioTracks().stream().filter(t -> t.number() == trackNumber)
        .findFirst().orElseThrow(
            () -> new CdRipperException("The disc has no audio track " + trackNumber + "."));
    if (!expectedToc.equals(cdDrives.readToc(drive))) {
      throw new CdRipperException("The disc in " + drive + " has changed. Put the original CD "
          + "back, or cancel and start again.");
    }

    Path target = trackFile(requireWorkFolder(workFolder), trackNumber);
    Path partial = target.resolveSibling(target.getFileName() + ".part");

    // Encoding takes a whole CPU core; stay out of the way of the music being played.
    Thread thread = Thread.currentThread();
    int priority = thread.getPriority();
    thread.setPriority(Thread.MIN_PRIORITY);
    try {
      long started = System.nanoTime();
      Files.createDirectories(target.getParent());
      try (CdDrives.SectorReader reader = cdDrives.openReader(drive);
          Mp3TrackEncoder encoder = new Mp3TrackEncoder(partial)) {
        copyTrack(reader, encoder, track, monitor);
        encoder.finish();
      }
      Files.move(partial, target, StandardCopyOption.REPLACE_EXISTING);
      log.info("Ripped CD track {} ({} s of audio) in {} s", trackNumber, track.lengthSeconds(),
          (System.nanoTime() - started) / 1_000_000_000L);
    } catch (IOException e) {
      throw new CdRipperException("Track " + trackNumber + " could not be ripped: "
          + e.getMessage(), e);
    } finally {
      thread.setPriority(priority);
      deleteQuietly(partial);
    }
  }

  private static void copyTrack(CdDrives.SectorReader reader, Mp3TrackEncoder encoder,
      TocTrack track, RipMonitor monitor) throws IOException {

    byte[] buffer = new byte[reader.maxSectorsPerRead() * DiscToc.BYTES_PER_SECTOR];
    int done = 0;
    int lastPercent = -1;
    while (done < track.sectorCount()) {
      monitor.throwIfCancelled();
      int count = Math.min(reader.maxSectorsPerRead(), track.sectorCount() - done);
      readWithRetry(reader, track.startSector() + done, count, buffer, monitor);
      encoder.write(buffer, count * DiscToc.BYTES_PER_SECTOR);
      done += count;
      int percent = (int) (done * 100L / track.sectorCount());
      if (percent != lastPercent) {
        lastPercent = percent;
        monitor.reportPercent(percent);
      }
    }
  }

  /**
   * After a failed read, reads the same stretch sector by sector with several tries each. A sector
   * that still cannot be read fails the track; it is never replaced with silence.
   */
  private static void readWithRetry(CdDrives.SectorReader reader, int start, int count,
      byte[] buffer, RipMonitor monitor) throws IOException {

    try {
      reader.read(start, count, buffer);
      return;
    } catch (IOException e) {
      log.warn("CD read failed, retrying sector by sector: {}", e.getMessage());
    }

    byte[] sector = new byte[DiscToc.BYTES_PER_SECTOR];
    for (int i = 0; i < count; i++) {
      for (int attempt = 1;; attempt++) {
        monitor.throwIfCancelled();
        try {
          reader.read(start + i, 1, sector);
          break;
        } catch (IOException e) {
          if (attempt == SECTOR_READ_ATTEMPTS) {
            throw new IOException("the disc is scratched or dirty (" + e.getMessage() + ")", e);
          }
          pause();
        }
      }
      System.arraycopy(sector, 0, buffer, i * DiscToc.BYTES_PER_SECTOR, sector.length);
    }
  }

  private static void pause() throws IOException {
    try {
      Thread.sleep(RETRY_PAUSE_MILLIS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IOException("the rip was interrupted", e);
    }
  }

  // ── Library ─────────────────────────────────────────────────────────────

  @Override
  public boolean isUseGenre() {
    return songLibraryService.isUseGenre();
  }

  @Override
  public boolean isRequiresMetadata() {
    return songLibraryProperties.isRequiresMetadata();
  }

  @Override
  public List<String> getGenreFolders() {

    RootFolderEntity root = ownRoot();
    Path rootPath = Path.of(root.getRootPath());
    return root.getGenres().stream().map(GenreFolderEntity::getNaturalIdentity).map(Path::of)
        .filter(path -> path.startsWith(rootPath) && !path.equals(rootPath))
        .map(path -> rootPath.relativize(path).toString().replace(File.separatorChar, '/'))
        .distinct().sorted(String.CASE_INSENSITIVE_ORDER).toList();
  }

  @Override
  public List<String> getIgnoredGenreFolders() {
    return songLibraryService.getIgnoredGenreFolders();
  }

  @Override
  public boolean isIgnored(String albumFolder) {
    return new IgnoredFolders(songLibraryService.getOwnLibraryRootPath()).contains(albumFolder);
  }

  @Override
  public String resolveAlbumFolder(AlbumLocationDto location) {
    return albumPath(location).toString();
  }

  private RootFolderEntity ownRoot() {
    return songLibraryService.getSongLibraryRoot(songLibraryService.getOwnLocationId());
  }

  private Path albumPath(AlbumLocationDto location) {

    String root = songLibraryService.getOwnLibraryRootPath();
    if (root == null || root.isBlank()) {
      throw new CdRipperException(
          "No music folder has been scanned yet. Use Rescan Library to pick one first.");
    }

    Path folder = Path.of(root);
    boolean artistLevel = true;
    if (isUseGenre()) {
      String genreFolder = location.genreFolder() == null ? "" : location.genreFolder();
      List<String> levels =
          Stream.of(genreFolder.split("/")).filter(level -> !level.isBlank()).toList();
      if (levels.isEmpty()) {
        throw new CdRipperException("Choose a genre folder.");
      }
      for (String level : levels) {
        folder = childFolder(folder, level);
      }
      artistLevel =
          !LibraryNames.SOUNDTRACKS.equalsIgnoreCase(folder.getFileName().toString());
    }
    if (artistLevel) {
      folder = childFolder(folder, location.artistFolder());
    }
    return childFolder(folder, location.albumFolder());
  }

  /** The existing child folder of that name in any upper/lower case, else the cleaned-up name. */
  private static Path childFolder(Path parent, String name) {

    String[] existing = parent.toFile()
        .list((dir, child) -> child.equalsIgnoreCase(name == null ? "" : name.strip()));
    if (existing != null && existing.length > 0) {
      return parent.resolve(existing[0]);
    }
    String cleaned = LibraryNames.folderName(name);
    existing = parent.toFile().list((dir, child) -> child.equalsIgnoreCase(cleaned));
    return parent.resolve(existing != null && existing.length > 0 ? existing[0] : cleaned);
  }

  @Override
  public AddRippedAlbumResult addAlbumToLibrary(AddRippedAlbumRequest request,
      ScanProgressMonitor monitor) {

    Path workFolder = requireWorkFolder(request.workFolder());
    Path albumFolder = albumPath(request.location());
    if (Files.exists(albumFolder)) {
      throw new CdRipperException("The folder " + albumFolder
          + " already exists. Enter another album folder name.");
    }
    if (request.tracks().isEmpty()) {
      throw new CdRipperException("No tracks have been ripped.");
    }

    placeAlbum(request, workFolder, albumFolder);
    if (isIgnored(albumFolder.toString())) {
      log.info("Ripped album placed in [{}], which is ignored", albumFolder);
      return new AddRippedAlbumResult(albumFolder.toString(), null, false, true, null);
    }
    log.info("Ripped album placed in [{}]; scanning the library", albumFolder);

    // The album brings its own cover art and metadata, so there is no reason to repeat failed
    // internet lookups for every other incomplete album in the library.
    monitor.setSkipInternetLookups(true);
    try {
      songLibraryService.scanFileSystemForSongs(monitor);
    } catch (Exception e) {
      throw new CdRipperException("The album was saved to " + albumFolder + ", but the library "
          + "could not be scanned (" + e.getMessage() + "). Use Rescan Library to add it.", e);
    }

    String albumIdentity = albumFolder.toString();
    boolean inLibrary = ownRoot().getAllAlbums().stream()
        .anyMatch(album -> albumIdentity.equalsIgnoreCase(album.getNaturalIdentity()));
    return new AddRippedAlbumResult(albumIdentity, monitor.getLibraryDelta(), inLibrary,
        false, monitor.getLicenseLimitNotice());
  }

  /**
   * Builds the album in a temporary folder next to its final place, then renames it, so that
   * neither a crash nor a scan running at the same time ever sees half an album.
   */
  private void placeAlbum(AddRippedAlbumRequest request, Path workFolder, Path albumFolder) {

    Path parent = albumFolder.getParent();
    Path staging = parent.resolve(STAGING_PREFIX + workFolder.getFileName());
    List<Path> createdFolders = missingFolders(parent);
    boolean placed = false;
    try {
      Files.createDirectories(staging);
      // Makes the scanner skip the folder on every operating system.
      Path ignoreMarker = Files.createFile(staging.resolve(SongScanner.IGNORE_MARKER_FILENAME));

      for (RippedTrackDto track : request.tracks()) {
        Path target = staging.resolve(LibraryNames.songFileName(track.artistName(),
            track.trackNumber(), track.songName()));
        Files.copy(trackFile(workFolder, track.discTrackNumber()), target);
        tagger.writeTags(target.toString(), track.artistName(), request.albumName(),
            track.trackNumber(), track.songName(), request.genre(), request.releaseDate(),
            request.recordLabel());
      }

      Path coverArt = workFolder.resolve(AlbumFolderEntity.COVER_ART_FILENAME);
      if (Files.exists(coverArt)) {
        Files.copy(coverArt, staging.resolve(AlbumFolderEntity.COVER_ART_FILENAME));
      }
      AlbumMetaDataFileEntity.writeMetadataFile(
          staging.resolve(AlbumFolderEntity.METADATA_FILENAME), request.genre(),
          request.coverArtUrl(), request.releaseDate(), request.recordLabel(),
          request.hasExplicit());

      Files.move(staging, albumFolder);
      placed = true;
      Files.delete(albumFolder.resolve(ignoreMarker.getFileName()));
    } catch (Exception e) {
      throw new CdRipperException("The album could not be saved to " + albumFolder + ": "
          + e.getMessage(), e);
    } finally {
      if (!placed) {
        deleteTree(staging);
        createdFolders.forEach(CdRipperServiceImpl::deleteIfEmpty);
      }
    }
  }

  /** Folders that do not exist yet, deepest first. */
  private static List<Path> missingFolders(Path folder) {

    List<Path> missing = new ArrayList<>();
    for (Path p = folder; p != null && !Files.exists(p); p = p.getParent()) {
      missing.add(p);
    }
    return missing;
  }

  // ── File helpers ────────────────────────────────────────────────────────

  private static void deleteIfEmpty(Path folder) {
    String[] children = folder.toFile().list();
    if (children != null && children.length == 0) {
      deleteQuietly(folder);
    }
  }

  private static void deleteQuietly(Path path) {
    try {
      Files.deleteIfExists(path);
    } catch (IOException e) {
      log.warn("Could not delete [{}]: {}", path, e.toString());
    }
  }

  private static void deleteTree(Path root) {

    if (!Files.exists(root)) {
      return;
    }
    try {
      Files.walkFileTree(root, new SimpleFileVisitor<>() {
        @Override
        public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
          deleteQuietly(file);
          return FileVisitResult.CONTINUE;
        }

        @Override
        public FileVisitResult postVisitDirectory(Path dir, IOException e) {
          deleteQuietly(dir);
          return FileVisitResult.CONTINUE;
        }
      });
    } catch (IOException e) {
      log.warn("Could not delete [{}]: {}", root, e.toString());
    }
  }
}
