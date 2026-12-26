package com.djt.jukeanator_engine.domain.cdripper.exception;

/** The operator stopped a rip; the unfinished track file has been deleted. */
public class CdRipCancelledException extends CdRipperException {
  private static final long serialVersionUID = 1L;

  public CdRipCancelledException() {
    super("The rip was stopped");
  }
}
