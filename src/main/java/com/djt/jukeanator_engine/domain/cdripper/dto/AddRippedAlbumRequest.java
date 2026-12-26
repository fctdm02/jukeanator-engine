package com.djt.jukeanator_engine.domain.cdripper.dto;

import java.util.List;

/**
 * Everything needed to add a ripped CD to the library. The cover art, if any, is already in the
 * work folder.
 */
public record AddRippedAlbumRequest(String workFolder, AlbumLocationDto location, String albumName,
    String genre, String releaseDate, String recordLabel, String coverArtUrl, boolean hasExplicit,
    List<RippedTrackDto> tracks) {

  public AddRippedAlbumRequest {
    tracks = List.copyOf(tracks);
  }
}
