package com.djt.jukeanator_engine.domain.songlibrary.dto;

import java.util.List;
import java.util.Objects;

/**
 * {@code genreName} is the artist's genre (its parent genre folder), or {@code null} when the
 * library has no genres (song-library.use-genre=false) -- shown as the second line of the Web UI's
 * Artists Hot Here tiles.
 */
public record ArtistDto(Integer artistId, String artistName, String coverArtPath,
    Integer albumCount, Integer songCount, Integer numPlays, List<AlbumDto> albums,
    String genreName) {

  public ArtistDto(Integer artistId, String artistName, String coverArtPath, Integer albumCount,
      Integer songCount, Integer numPlays, List<AlbumDto> albums) {
    this(artistId, artistName, coverArtPath, albumCount, songCount, numPlays, albums, null);
  }

  public int numAlbums() {
    return albums.size();
  }

  @Override
  public boolean equals(Object obj) {
    if (this == obj)
      return true;
    if (obj == null || getClass() != obj.getClass())
      return false;
    ArtistDto other = (ArtistDto) obj;
    return Objects.equals(artistId, other.artistId);
  }

  @Override
  public int hashCode() {
    return Objects.hash(artistId);
  }

  @Override
  public String toString() {
    return "ArtistDto [" + artistName + "]";
  }
}
