package com.djt.jukeanator_engine.domain.songlibrary.dto;

import java.util.List;

/**
 * A published release found for an audio CD, with its track list.
 *
 * @param releaseDate release year, or blank
 * @param genre raw MusicBrainz genre, or blank
 * @param discNumber which disc of the release this is (1 for a single disc)
 * @param discCount number of discs in the release
 * @param exactMatch true when MusicBrainz knows this very disc; false for a similar disc or a
 *        text search result
 */
public record DiscReleaseDto(String releaseId, String artistName, String albumName,
    String releaseDate, String recordLabel, String country, String genre, String coverArtUrl,
    int discNumber, int discCount, List<DiscTrackDto> tracks, boolean exactMatch) {

  public DiscReleaseDto {
    tracks = List.copyOf(tracks);
  }

  /** The album name, with the disc number added for a multi-disc release. */
  public String albumFolderName() {
    return discCount > 1 ? albumName + " - Disc " + discNumber : albumName;
  }
}
