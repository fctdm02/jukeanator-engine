package com.djt.jukeanator_engine.domain.songqueue.exception;

/**
 * Thrown when a song cannot be queued because the queue already holds as many songs as the license
 * allows (see {@code LicenseFeatures.maxQueueSize()}). A {@link SongNotEligibleException}, so the
 * REST and slave-command layers report it the same way; thrown before the queue changes.
 */
public class QueueFullException extends SongNotEligibleException {

  private static final long serialVersionUID = 1L;

  public QueueFullException(String message) {
    super(message);
  }
}
