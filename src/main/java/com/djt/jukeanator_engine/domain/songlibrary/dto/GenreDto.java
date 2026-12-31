package com.djt.jukeanator_engine.domain.songlibrary.dto;

import com.djt.jukeanator_engine.domain.songlibrary.model.MediaType;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/** @param mediaType what the genre's albums hold: music, videos or karaoke */
public record GenreDto(Integer genreId, String genreName, List<Integer> albumIds, Integer numPlays,
    @JsonInclude(value = JsonInclude.Include.CUSTOM, valueFilter = MusicFilter.class)
    MediaType mediaType) {

  public GenreDto {
    mediaType = mediaType == null ? MediaType.AUDIO : mediaType;
  }

  public GenreDto(Integer genreId, String genreName, List<Integer> albumIds, Integer numPlays) {
    this(genreId, genreName, albumIds, numPlays, MediaType.AUDIO);
  }
}
