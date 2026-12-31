package com.djt.jukeanator_engine.domain.songqueue.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * {@code priority} positions the entry in the queue. A normal play is always priority 1; a priority
 * play is only allowed above a priority-1 song (see {@code SongQueueService.isPriorityPlayAllowed})
 * and so is always priority 2 or higher. {@code priorityPlay} names which button the caller
 * pressed and carries that intent through to eligibility checks and credit charging; see
 * {@code CreditCostCalculator}.
 */
/**
 * @param singerName who will sing a karaoke song; null if not given, and then left out of JSON,
 *        since an older jukebox rejects a message with a field it does not know
 */
public record AddSongToQueueRequest(String username, Integer albumId, Integer songId,
    Integer priority, boolean priorityPlay,
    @JsonInclude(JsonInclude.Include.NON_NULL) String singerName) {

  public static final int MAX_SINGER_NAME_LENGTH = 40;

  public AddSongToQueueRequest(String username, Integer albumId, Integer songId, Integer priority,
      boolean priorityPlay) {
    this(username, albumId, songId, priority, priorityPlay, null);
  }

  /** The name on one line and not too long, or null if there is none. */
  public static String cleanSingerName(String singerName) {
    if (singerName == null) {
      return null;
    }
    String clean = singerName.replaceAll("[\\p{Cntrl}\\s]+", " ").trim();
    if (clean.length() > MAX_SINGER_NAME_LENGTH) {
      int end = MAX_SINGER_NAME_LENGTH;
      if (Character.isHighSurrogate(clean.charAt(end - 1))) {
        end--;
      }
      clean = clean.substring(0, end).trim();
    }
    return clean.isEmpty() ? null : clean;
  }
}
