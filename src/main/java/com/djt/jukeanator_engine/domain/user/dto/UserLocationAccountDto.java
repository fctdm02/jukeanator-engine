package com.djt.jukeanator_engine.domain.user.dto;

import java.io.Serializable;
import java.util.List;
import com.djt.jukeanator_engine.domain.songqueue.dto.SongIdentifier;

/**
 * Plain, human-readable JSON representation of a {@code UserLocationAccountEntity}, nested under
 * its owning {@link UserDto}.
 */
public record UserLocationAccountDto(Integer persistentIdentity, Integer locationId,
    int numCredits, List<SongIdentifier> songPlayHistory, List<PlaylistDto> playlists,
    List<UserSongCreditUsageEntryDto> songCreditUsages,
    List<UserAddFundsTransactionEntryDto> addFundsTransactions) implements Serializable {

  // Empty, never null: a list absent from an older file is read as null.

  public List<SongIdentifier> songPlayHistory() {
    return songPlayHistory == null ? List.of() : songPlayHistory;
  }

  public List<PlaylistDto> playlists() {
    return playlists == null ? List.of() : playlists;
  }

  public List<UserSongCreditUsageEntryDto> songCreditUsages() {
    return songCreditUsages == null ? List.of() : songCreditUsages;
  }

  public List<UserAddFundsTransactionEntryDto> addFundsTransactions() {
    return addFundsTransactions == null ? List.of() : addFundsTransactions;
  }
}
