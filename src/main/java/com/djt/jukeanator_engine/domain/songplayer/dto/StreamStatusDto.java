package com.djt.jukeanator_engine.domain.songplayer.dto;

/**
 * What the phone app's native Stream to Device player needs from one poll, from
 * {@code GET /api/locations/{id}/song-player/streamStatus?st=}. It authenticates with the stream
 * token alone, so the player keeps working while the app's Web UI is suspended in the background.
 *
 * @param status the jukebox's player status
 * @param elapsedSeconds how far into the song the jukebox is, or null when nothing is playing
 * @param totalSeconds the song's length, or null when unknown
 * @param songKey {@code albumId_songId}, the same key the Web UI uses; null when nothing is
 *        playing
 * @param token a fresh stream token, present only when the one used expires soon (see
 *        {@code SongStreamServiceImpl#TOKEN_RENEWAL_WINDOW_MS}); use it from then on
 * @param tokenExpiresInSeconds seconds until {@code token} expires, or null without one
 */
public record StreamStatusDto(
    SongPlayerStatus status,
    Long elapsedSeconds,
    Long totalSeconds,
    String songKey,
    String songName,
    String artistName,
    String albumName,
    Integer albumId,
    String token,
    Long tokenExpiresInSeconds) {
}
