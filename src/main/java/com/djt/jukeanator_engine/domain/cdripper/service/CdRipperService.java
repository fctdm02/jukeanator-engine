package com.djt.jukeanator_engine.domain.cdripper.service;

import java.util.List;
import com.djt.jukeanator_engine.domain.cdripper.dto.AddRippedAlbumRequest;
import com.djt.jukeanator_engine.domain.cdripper.dto.AddRippedAlbumResult;
import com.djt.jukeanator_engine.domain.cdripper.dto.AlbumLocationDto;
import com.djt.jukeanator_engine.domain.cdripper.model.DiscToc;
import com.djt.jukeanator_engine.domain.songlibrary.dto.DiscReleaseDto;
import com.djt.jukeanator_engine.domain.songlibrary.service.ScanProgressMonitor;

/**
 * Rips an audio CD to 320 kbps MP3 files and adds it to this instance's song library. Used by the
 * Admin panel's Rip CD wizard. Every method may block on the drive, the network or the disk, so
 * none may be called on the Swing event thread, apart from the plain settings getters.
 *
 * <p>
 * Failures are reported as
 * {@link com.djt.jukeanator_engine.domain.cdripper.exception.CdRipperException}, whose message is
 * written for the operator.
 */
public interface CdRipperService {

  /** CD drives of this computer, e.g. {@code D:} or {@code /dev/sr0}; may be empty. */
  List<String> listDrives();

  /** Reads the disc's track layout; fails if there is no audio CD in the drive. */
  DiscToc readToc(String drive);

  void eject(String drive);

  /** Looks the disc up at MusicBrainz: the very disc if known, else discs with a similar layout. */
  List<DiscReleaseDto> lookupDisc(DiscToc toc);

  /** Searches MusicBrainz by name, best track-count match first. */
  List<DiscReleaseDto> searchReleases(String artistName, String albumName, DiscToc toc);

  /** Creates an empty work folder for one CD, deleting any left behind by earlier runs. */
  String createWorkFolder();

  void deleteWorkFolder(String workFolder);

  /** The path the cover art has to be saved at to be added along with the album. */
  String coverArtPath(String workFolder);

  /** Downloads and resizes cover art into the work folder. */
  void downloadCoverArt(String workFolder, String coverArtUrl);

  /**
   * Rips one track into the work folder, replacing an earlier rip of the same track.
   *
   * @param expectedToc the disc identified earlier; the rip is refused if another disc is now in
   *        the drive
   * @throws com.djt.jukeanator_engine.domain.cdripper.exception.CdRipCancelledException if cancelled
   *         through {@code monitor}
   */
  void ripTrack(String drive, DiscToc expectedToc, int trackNumber, String workFolder,
      RipMonitor monitor);

  /** Whether albums are filed under genre folders on this instance. */
  boolean isUseGenre();

  /** Whether release year and record label must be filled in. */
  boolean isRequiresMetadata();

  /** Genre folders already in the library, relative to the music folder. */
  List<String> getGenreFolders();

  /** Genre folders that library scans skip, relative to the music folder. */
  List<String> getIgnoredGenreFolders();

  /**
   * The full path an album would get, reusing existing folders whatever their upper and lower
   * case. Fails if a name cannot be used, or no music folder has been scanned yet.
   */
  String resolveAlbumFolder(AlbumLocationDto location);

  /** Whether library scans would skip an album in this folder. */
  boolean isIgnored(String albumFolder);

  /**
   * Names and tags the ripped tracks, moves them into the library and scans it, except when the
   * genre is ignored and a scan would not find the album. An album folder
   * that already exists is never touched. If the scan itself fails, the album stays in place and
   * the message says so.
   */
  AddRippedAlbumResult addAlbumToLibrary(AddRippedAlbumRequest request,
      ScanProgressMonitor monitor);
}
