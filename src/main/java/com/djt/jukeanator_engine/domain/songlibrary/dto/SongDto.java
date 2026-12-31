package com.djt.jukeanator_engine.domain.songlibrary.dto;

import com.djt.jukeanator_engine.domain.songlibrary.model.MediaType;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.io.Serializable;
import java.util.Objects;

public record SongDto(Integer genreId, String genreName, Integer artistId, String artistName,
    Integer albumId, String albumName, String coverArtPath, Integer songId, String songName,
    Integer trackNumber, Integer numPlays,
    @JsonInclude(value = JsonInclude.Include.CUSTOM, valueFilter = MusicFilter.class)
    MediaType mediaType)
    implements Serializable {

  /** The media type is missing in data saved or sent by a version that only knew music. */
  public SongDto {
    mediaType = mediaType == null ? MediaType.AUDIO : mediaType;
  }

  public SongDto(Integer genreId, String genreName, Integer artistId, String artistName,
      Integer albumId, String albumName, String coverArtPath, Integer songId, String songName,
      Integer trackNumber, Integer numPlays) {
    this(genreId, genreName, artistId, artistName, albumId, albumName, coverArtPath, songId,
        songName, trackNumber, numPlays, MediaType.AUDIO);
  }

  @Override
  public boolean equals(Object obj) {
    if (this == obj)
      return true;
    if (obj == null || getClass() != obj.getClass())
      return false;
    SongDto other = (SongDto) obj;
    return Objects.equals(albumId, other.albumId) && Objects.equals(songId, other.songId);
  }

  @Override
  public int hashCode() {
    return Objects.hash(albumId, songId);
  }

  @Override
  public String toString() {
    return "SongDto [artistId=" + artistId + ", artistName=" + artistName + ", albumId=" + albumId
        + ", albumName=" + albumName + ", songId=" + songId + ", songName=" + songName
        + ", trackNumber=" + trackNumber + "]";
  }
}
