package com.djt.jukeanator_engine.domain.cdripper.exception;

/** A CD could not be read, ripped or added to the library. The message is shown to the operator. */
public class CdRipperException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  public CdRipperException(String message) {
    super(message);
  }

  public CdRipperException(String message, Throwable cause) {
    super(message, cause);
  }
}
