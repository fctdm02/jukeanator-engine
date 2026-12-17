package com.djt.jukeanator_engine.domain.songqueue.dto;

/**
 * A location's song-queue rules, shown to patrons before they pick several songs at once (Web UI
 * Select Multiple): no more than {@code maximumConsecutiveSongPlaysByArtist} songs by the same
 * artist in a row, and no song again within {@code minimumMinutesBetweenSongPlays} of its last
 * play.
 */
public record SongQueueRulesDto(int maximumConsecutiveSongPlaysByArtist,
    int minimumMinutesBetweenSongPlays) {
}
