package com.djt.jukeanator_engine.domain.songplayer.exception;

import static java.util.Objects.requireNonNull;

/**
 * Stream to Device was refused, for {@link #getReason()}. Answered with 403, the reason included
 * in the body as {@code reason} so the Web UI can tell the user what to do (see
 * {@code GlobalExceptionHandler}).
 */
public class StreamToDeviceDeniedException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  /** Why Stream to Device was refused. */
  public enum Reason {
    /** This instance does not offer it: not a Professional license, or master. */
    NOT_LICENSED,
    /** Licensed, but the administrator has not turned it on (song-player.enable-stream-to-device). */
    NOT_ENABLED,
    /** As many devices as song-player.max-concurrent-streams allows are already streaming. */
    LIMIT_REACHED,
    /** The request comes from the jukebox computer itself, which already plays the music. */
    SAME_MACHINE,
    /** The stream token is missing, expired or not valid; a new one is needed. */
    INVALID_TOKEN,
    /** Not signed in. */
    NOT_SIGNED_IN
  }

  private final Reason reason;

  public StreamToDeviceDeniedException(Reason reason, String message) {
    super(message);
    this.reason = requireNonNull(reason, "reason cannot be null");
  }

  public Reason getReason() {
    return reason;
  }
}
