package com.djt.jukeanator_engine.domain.cdripper.model;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * The table of contents of an audio CD, and the MusicBrainz disc ID computed from it. The ID
 * depends only on the disc, so a CD is identified the same way on Windows and Linux.
 *
 * @param tracks every track of the audio session, in disc order
 * @param leadOutSector first sector after the last track (without the 150-sector lead-in)
 * @see <a href="https://musicbrainz.org/doc/Disc_ID_Calculation">Disc ID calculation</a>
 */
public record DiscToc(List<TocTrack> tracks, int leadOutSector) {

  public static final int SECTORS_PER_SECOND = 75;
  /** Bytes of 16-bit stereo audio in one sector. */
  public static final int BYTES_PER_SECTOR = 2352;

  /** MusicBrainz counts sectors from the start of the disc, two seconds before track 1. */
  private static final int LEAD_IN_SECTORS = 150;
  /** Lead-out plus lead-in between the audio and the data session of an Enhanced CD. */
  private static final int SESSION_GAP_SECTORS = 11_400;
  private static final int MAX_TRACKS = 99;

  /** One track entry as reported by the drive. */
  public record Entry(int number, int startSector, boolean audio) {
  }

  public DiscToc {
    tracks = List.copyOf(tracks);
  }

  /**
   * Builds the table of contents from the drive's entries. The data session at the end of an
   * Enhanced CD is left out, and the audio session's own lead-out is used in its place.
   */
  public static DiscToc of(List<Entry> entries, int leadOutSector) {

    List<Entry> kept = new ArrayList<>(entries);
    int leadOut = leadOutSector;
    boolean hasAudio = kept.stream().anyMatch(Entry::audio);
    while (hasAudio && !kept.getLast().audio()) {
      leadOut = kept.removeLast().startSector() - SESSION_GAP_SECTORS;
    }

    List<TocTrack> tracks = new ArrayList<>();
    for (int i = 0; i < kept.size(); i++) {
      Entry entry = kept.get(i);
      int end = i + 1 < kept.size() ? kept.get(i + 1).startSector() : leadOut;
      tracks.add(new TocTrack(entry.number(), entry.startSector(),
          Math.max(0, end - entry.startSector()), entry.audio()));
    }
    return new DiscToc(tracks, leadOut);
  }

  public List<TocTrack> audioTracks() {
    return tracks.stream().filter(TocTrack::audio).toList();
  }

  public int audioSeconds() {
    return audioTracks().stream().mapToInt(TocTrack::sectorCount).sum() / SECTORS_PER_SECOND;
  }

  /** The 28-character MusicBrainz disc ID. */
  public String discId() {

    StringBuilder text = new StringBuilder();
    text.append(String.format("%02X", tracks.getFirst().number()));
    text.append(String.format("%02X", tracks.getLast().number()));
    int[] offsets = new int[MAX_TRACKS + 1];
    offsets[0] = leadOutSector + LEAD_IN_SECTORS;
    for (TocTrack track : tracks) {
      offsets[track.number()] = track.startSector() + LEAD_IN_SECTORS;
    }
    for (int offset : offsets) {
      text.append(String.format("%08X", offset));
    }

    try {
      byte[] digest = MessageDigest.getInstance("SHA-1")
          .digest(text.toString().getBytes(StandardCharsets.US_ASCII));
      return Base64.getEncoder().encodeToString(digest).replace('+', '.').replace('/', '_')
          .replace('=', '-');
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-1 is not available", e);
    }
  }

  /** First track, last track, lead-out and every track offset, as the MusicBrainz lookup wants. */
  public String musicBrainzToc() {

    StringBuilder toc = new StringBuilder();
    toc.append(tracks.getFirst().number()).append('+').append(tracks.getLast().number());
    toc.append('+').append(leadOutSector + LEAD_IN_SECTORS);
    for (TocTrack track : tracks) {
      toc.append('+').append(track.startSector() + LEAD_IN_SECTORS);
    }
    return toc.toString();
  }
}
