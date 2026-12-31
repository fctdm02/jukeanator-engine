package com.djt.jukeanator_engine.domain.videokaraoke;

import com.djt.jukeanator_engine.domain.songlibrary.model.MediaType;
import com.djt.jukeanator_engine.domain.songlibrary.model.RootFolderEntity;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Reads artist and title from the names of video and karaoke files, which differ from the
 * {@code <artist>-<track>-<title>} names of music files. Files are never renamed.
 */
public final class MediaFilenameParser {

  // "SC2002-04 - Patsy Cline - Crazy": disc, track, rest. The disc is the album, never the artist.
  private static final Pattern DISC_AND_TRACK =
      Pattern.compile("^([A-Za-z]{0,8}[ _]?\\d{1,6}[A-Za-z]?)\\s*-\\s*(\\d{1,3})(?:\\s*-\\s*|\\s+)(.+)$");
  // "SC7211_10 - Crazy (You Drive Me) - Spears, Britney": with an underscore, the title is first.
  private static final Pattern DISC_AND_TRACK_TITLE_FIRST =
      Pattern.compile("^[A-Za-z]{1,8}\\d{1,6}_(\\d{1,3})\\s+-\\s+(.+)\\s-\\s(.+?)$");
  // "Cher-04-Believe", as for music files
  private static final Pattern ARTIST_TRACK_TITLE =
      Pattern.compile("^(.*?\\D.*?)\\s*-\\s*(\\d{1,3})\\s*-\\s*(.+)$");
  // "04 - Patsy Cline - Crazy"
  private static final Pattern TRACK_ONLY = Pattern.compile("^(\\d{1,2})\\s*-\\s+(.+)$");
  private static final Pattern SEPARATOR = Pattern.compile("\\s+[-~\u2013]+\\s+");
  // "Robert Palmer- Simply Irresistible"
  private static final Pattern LOOSE_SEPARATOR = Pattern.compile("-+\\s+");
  // "Cher  Baby Don't Go"
  private static final Pattern WIDE_GAP = Pattern.compile("\\s{2,}");
  // Channel names that some videos carry before the artist
  private static final Pattern LABEL =
      Pattern.compile("^(?:MTV(?: MUSIC)?|VH-?1|VEVO)\\s+-+\\s+(?=.+\\s-+\\s)", Pattern.CASE_INSENSITIVE);

  private static final Pattern CONNECTOR =
      Pattern.compile(",?\\s+(?:&|and|with|feat\\.?|featuring|/|w/)\\s+", Pattern.CASE_INSENSITIVE);
  private static final Pattern LAST_FIRST = Pattern.compile("^([^,]+),\\s+([^,]+)$");
  private static final Pattern LAST_FIRST_BAND =
      Pattern.compile("^([^,]+),\\s+([^,]+),\\s+(Band|Group)$", Pattern.CASE_INSENSITIVE);
  private static final Pattern NAME_SUFFIX =
      Pattern.compile("^(.+?)\\s+(Jr\\.?|Sr\\.?|II|III)$", Pattern.CASE_INSENSITIVE);

  private static final Map<String, String> NAMES_WITH_COMMAS = loadNamesWithCommas();

  private MediaFilenameParser() {}

  public static ParsedMediaName parse(MediaType mediaType, String filename) {
    return mediaType == MediaType.KARAOKE ? parseKaraoke(filename) : parseVideo(filename);
  }

  public static ParsedMediaName parseKaraoke(String filename) {

    String name = withoutExtension(filename);
    Integer track = null;

    Matcher matcher = DISC_AND_TRACK_TITLE_FIRST.matcher(name);
    if (matcher.matches()) {
      return new ParsedMediaName(Integer.valueOf(matcher.group(1)),
          flipLastNameFirst(clean(matcher.group(3))), clean(matcher.group(2)));
    }
    matcher = DISC_AND_TRACK.matcher(name);
    if (matcher.matches()) {
      track = Integer.valueOf(matcher.group(2));
      name = matcher.group(3);
    } else {
      matcher = TRACK_ONLY.matcher(name);
      if (matcher.matches()) {
        track = Integer.valueOf(matcher.group(1));
        name = matcher.group(2);
      }
    }
    ParsedMediaName parsed = splitArtistAndTitle(track, name);
    return new ParsedMediaName(parsed.trackNumber(), flipLastNameFirst(parsed.artistName()),
        parsed.title());
  }

  public static ParsedMediaName parseVideo(String filename) {

    String name = LABEL.matcher(withoutExtension(filename)).replaceFirst("");
    return splitArtistAndTitle(null, name);
  }

  /** Tries the clearest way of separating artist and title first, and the vaguest last. */
  private static ParsedMediaName splitArtistAndTitle(Integer track, String name) {

    if (track == null) {
      Matcher matcher = ARTIST_TRACK_TITLE.matcher(name);
      if (matcher.matches()) {
        return new ParsedMediaName(Integer.valueOf(matcher.group(2)), clean(matcher.group(1)),
            clean(matcher.group(3)));
      }
    }
    for (Pattern separator : List.of(SEPARATOR, LOOSE_SEPARATOR, WIDE_GAP)) {
      String[] parts = separator.split(name, 2);
      if (parts.length == 2 && !parts[0].isBlank() && !parts[1].isBlank()) {
        return new ParsedMediaName(track, clean(parts[0]), clean(parts[1]));
      }
    }
    return new ParsedMediaName(track, RootFolderEntity.UNKNOWN_ARTIST, clean(name));
  }

  /**
   * "Cassidy, Eva" becomes "Eva Cassidy" and "Jennings, Waylon & Nelson, Willie" becomes
   * "Waylon Jennings & Willie Nelson". Names that really have a comma are left alone.
   */
  static String flipLastNameFirst(String artist) {

    if (artist.indexOf(',') < 0) {
      return artist;
    }
    String exception = NAMES_WITH_COMMAS.get(key(artist));
    if (exception != null) {
      return exception;
    }
    Matcher band = LAST_FIRST_BAND.matcher(artist);
    if (band.matches()) {
      return band.group(2) + " " + band.group(1) + " " + band.group(3);
    }
    StringBuilder flipped = new StringBuilder();
    Matcher connector = CONNECTOR.matcher(artist);
    int from = 0;
    while (connector.find()) {
      flipped.append(flipOne(artist.substring(from, connector.start())))
          .append(connector.group().replaceFirst("^,", ""));
      from = connector.end();
    }
    return flipped.append(flipOne(artist.substring(from))).toString();
  }

  private static String flipOne(String name) {

    Matcher matcher = LAST_FIRST.matcher(name);
    if (!matcher.matches()) {
      return name;
    }
    String last = matcher.group(1).trim();
    String first = matcher.group(2).trim();
    if (first.matches("(?i)Jr\\.?|Sr\\.?|II|III")) {
      return last + " " + first;
    }
    Matcher suffix = NAME_SUFFIX.matcher(first);
    return suffix.matches() ? suffix.group(1) + " " + last + " " + suffix.group(2)
        : first + " " + last;
  }

  private static String withoutExtension(String filename) {
    int dot = filename.lastIndexOf('.');
    return (dot > 0 ? filename.substring(0, dot) : filename).strip();
  }

  private static String clean(String value) {
    return value.replaceAll("[\\p{Cc}\\p{Cf}\\p{Co}\\p{Cn}]", "").replaceAll("\\s+", " ").strip();
  }

  private static String key(String artist) {
    return artist.toLowerCase(Locale.ROOT).replace("&", "and").replace(", and ", " and ").replaceAll("\\s+", " ").strip();
  }

  private static Map<String, String> loadNamesWithCommas() {
    try (InputStream in =
        MediaFilenameParser.class.getResourceAsStream("artist-names-with-commas.txt");
        BufferedReader reader =
            new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
      return reader.lines().filter(line -> !line.isBlank() && !line.startsWith("#"))
          .map(line -> line.split("\\s*=>\\s*", 2))
          .collect(Collectors.toUnmodifiableMap(entry -> key(entry[0]),
              entry -> entry[entry.length - 1].strip()));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
