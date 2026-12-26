package com.djt.jukeanator_engine.domain.cdripper.service;

import static java.util.Objects.requireNonNull;
import java.util.function.IntConsumer;
import com.djt.jukeanator_engine.domain.cdripper.exception.CdRipCancelledException;

/**
 * Two-way channel between a running rip and the wizard: the rip reports percent complete for the
 * current track, and the wizard can cancel from any thread.
 */
public class RipMonitor {

  private final IntConsumer percentListener;
  private volatile boolean cancelRequested;

  /** @param percentListener called on the ripping thread each time the percentage changes */
  public RipMonitor(IntConsumer percentListener) {
    this.percentListener = requireNonNull(percentListener, "percentListener cannot be null");
  }

  public void requestCancel() {
    this.cancelRequested = true;
  }

  public boolean isCancelRequested() {
    return this.cancelRequested;
  }

  public void throwIfCancelled() {
    if (this.cancelRequested) {
      throw new CdRipCancelledException();
    }
  }

  public void reportPercent(int percent) {
    this.percentListener.accept(percent);
  }
}
