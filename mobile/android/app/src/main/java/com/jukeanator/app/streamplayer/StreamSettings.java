package com.jukeanator.app.streamplayer;

/** What {@link StreamPlayerPlugin#start} passes to the player service. */
final class StreamSettings {

  final String serverUrl;
  final int locationId;
  final String token;
  /** Epoch milliseconds, 0 when unknown. */
  final long tokenExpiresAt;
  /** Cover art address with {@code {albumId}} to replace, or null. */
  final String coverArtUrlTemplate;

  StreamSettings(String serverUrl, int locationId, String token, long tokenExpiresAt,
      String coverArtUrlTemplate) {
    this.serverUrl = serverUrl;
    this.locationId = locationId;
    this.token = token;
    this.tokenExpiresAt = tokenExpiresAt;
    this.coverArtUrlTemplate = coverArtUrlTemplate;
  }

  /** Same jukebox: a new start only updates the token instead of restarting the song. */
  boolean sameJukebox(StreamSettings other) {
    return other != null && serverUrl.equals(other.serverUrl) && locationId == other.locationId;
  }
}
