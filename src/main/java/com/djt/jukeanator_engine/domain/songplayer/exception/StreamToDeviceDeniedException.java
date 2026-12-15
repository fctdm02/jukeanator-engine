package com.djt.jukeanator_engine.domain.songplayer.exception;

/**
 * Stream to Device was refused: this instance does not offer it (not a Professional license, or
 * master), the request comes from the jukebox computer itself, or the stream token is not valid.
 * Answered with 403 (see {@code GlobalExceptionHandler}).
 */
public class StreamToDeviceDeniedException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  public StreamToDeviceDeniedException(String message) {
    super(message);
  }
}
