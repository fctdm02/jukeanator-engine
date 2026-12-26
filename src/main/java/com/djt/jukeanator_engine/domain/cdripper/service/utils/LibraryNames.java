package com.djt.jukeanator_engine.domain.cdripper.service.utils;

import java.util.Collection;
import java.util.Set;
import java.util.stream.Collectors;
import com.djt.jukeanator_engine.domain.cdripper.exception.CdRipperException;
import com.djt.jukeanator_engine.domain.songlibrary.model.SongFileEntity;

/**
 * Turns artist, album and song names into folder and file names that work on both Windows and
 * Linux, and that the library scanner reads back correctly.
 */
public final class LibraryNames {

  public static final String COMPILATIONS = "Compilations";
  /** Genre folder whose albums sit directly under it, with no artist level (see SongScanner). */
  public static final String SOUNDTRACKS = "Soundtracks";

  /** What MusicBrainz and other music sites call the album artist of a compilation. */
  private static final String VARIOUS_ARTISTS = "Various Artists";

  private static final int MAX_FOLDER_LENGTH = 100;
  private static final int MAX_ARTIST_LENGTH = 70;
  private static final int MAX_SONG_LENGTH = 100;
  private static final Set<String> RESERVED_ON_WINDOWS = Set.of("CON", "PRN", "AUX", "NUL",
      "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9", "LPT1", "LPT2",
      "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9");

  private LibraryNames() {}

  /**
   * @throws CdRipperException if nothing usable is left of the name
   */
  public static String folderName(String name) {

    String cleaned = clean(name, MAX_FOLDER_LENGTH);
    if (cleaned.isEmpty()) {
      throw new CdRipperException("'" + (name == null ? "" : name)
          + "' cannot be used as a folder name. Enter another name.");
    }
    int dot = cleaned.indexOf('.');
    String base = dot < 0 ? cleaned : cleaned.substring(0, dot);
    return RESERVED_ON_WINDOWS.contains(base.strip().toUpperCase()) ? "_" + cleaned : cleaned;
  }

  /** {@code Song Artist - 01 - Song Name.mp3}. */
  public static String songFileName(String artistName, int trackNumber, String songName) {

    String artist = clean(artistName, MAX_ARTIST_LENGTH);
    String song = clean(songName, MAX_SONG_LENGTH);
    if (artist.isEmpty()) {
      artist = "Unknown";
    }
    if (song.isEmpty()) {
      song = "Track " + trackNumber;
    }

    String fileName = format(artist, trackNumber, song);
    if (!readsBackAs(fileName, artist, trackNumber, song)) {
      // The scanner takes the first number between two hyphens as the track number, so an artist
      // such as "Blink-182" would be read as artist "Blink", track 182.
      artist = artist.replace('-', ' ').replaceAll("\\s+", " ").strip();
      fileName = format(artist.isEmpty() ? "Unknown" : artist, trackNumber, song);
    }
    return fileName;
  }

  /** The album artist as this library names it: {@value #COMPILATIONS} for "Various Artists". */
  public static String albumArtist(String artistName) {
    return VARIOUS_ARTISTS.equalsIgnoreCase(artistName) ? COMPILATIONS : artistName;
  }

  /** The album artist to search the internet for; the reverse of {@link #albumArtist}. */
  public static String searchArtist(String artistName) {
    return COMPILATIONS.equalsIgnoreCase(artistName) ? VARIOUS_ARTISTS : artistName;
  }

  /** The library's own rule: at least two different song artists make a compilation. */
  public static boolean isCompilation(Collection<String> songArtists) {
    return songArtists.stream().filter(artist -> artist != null && !artist.isBlank())
        .map(artist -> artist.strip().toLowerCase()).filter(artist -> !artist.equals("unknown"))
        .collect(Collectors.toSet()).size() >= 2;
  }

  private static String format(String artist, int trackNumber, String song) {
    return String.format("%s - %02d - %s.mp3", artist, trackNumber, song);
  }

  private static boolean readsBackAs(String fileName, String artist, int trackNumber,
      String song) {
    return artist.equals(SongFileEntity.extractArtistName(fileName))
        && song.equals(SongFileEntity.extractSongName(fileName))
        && Integer.valueOf(trackNumber).equals(SongFileEntity.extractTrackNumber(fileName));
  }

  private static String clean(String name, int maxLength) {

    if (name == null) {
      return "";
    }
    String cleaned = name.replaceAll("[\\p{Cc}\\p{Cf}]", "").replaceAll("[/\\\\|:]", "-")
        .replace('"', '\'').replaceAll("[?*<>]", "").replaceAll("\\s+", " ").strip();
    if (cleaned.length() > maxLength) {
      cleaned = cleaned.substring(0, maxLength);
    }
    // A leading dot hides the name on Linux; Windows drops trailing dots and spaces.
    return cleaned.replaceAll("^[.\\s]+", "").replaceAll("[.\\s]+$", "");
  }
}
