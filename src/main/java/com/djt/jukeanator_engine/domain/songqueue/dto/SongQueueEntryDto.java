package com.djt.jukeanator_engine.domain.songqueue.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.io.Serializable;
import java.util.Objects;
import com.djt.jukeanator_engine.domain.songlibrary.dto.SongDto;

public record SongQueueEntryDto(String username, SongDto song, Integer priority,
    String songPath, @JsonInclude(JsonInclude.Include.NON_NULL) String singerName)
    implements Serializable {

  public SongQueueEntryDto(String username, SongDto song, Integer priority, String songPath) {
    this(username, song, priority, songPath, null);
  }

  /** The song's name, after the name of its singer if one was given: "Tom - Crazy". */
  public String titleWithSinger() {
    return singerName != null ? singerName + " - " + song.songName() : song.songName();
  }

  @Override
  public boolean equals(Object obj) {
    if (this == obj)
      return true;
    if (obj == null || getClass() != obj.getClass())
      return false;
    SongQueueEntryDto other = (SongQueueEntryDto) obj;
    return Objects.equals(songPath, other.songPath);
  }

  @Override
  public int hashCode() {
    return Objects.hash(songPath);
  }
}
