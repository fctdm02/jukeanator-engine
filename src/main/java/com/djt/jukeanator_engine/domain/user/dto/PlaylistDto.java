package com.djt.jukeanator_engine.domain.user.dto;

import java.io.Serializable;
import java.util.List;
import java.util.Objects;
import com.djt.jukeanator_engine.domain.songqueue.dto.SongIdentifier;

/**
 * Plain, human-readable JSON representation of a {@code PlaylistEntity}, nested under its owning
 * {@link UserLocationAccountDto}.
 */
public record PlaylistDto(Integer persistentIdentity, String name, List<SongIdentifier> songs)
    implements Serializable {

  /** Empty, never null: a list absent from an older file is read as null. */
  public List<SongIdentifier> songs() {
    return songs == null ? List.of() : songs;
  }

  @Override
  public boolean equals(Object obj) {
    if (this == obj)
      return true;
    if (obj == null || getClass() != obj.getClass())
      return false;
    PlaylistDto other = (PlaylistDto) obj;
    return Objects.equals(persistentIdentity, other.persistentIdentity)
        && Objects.equals(name, other.name);
  }

  @Override
  public int hashCode() {
    return Objects.hash(persistentIdentity, name);
  }
}
