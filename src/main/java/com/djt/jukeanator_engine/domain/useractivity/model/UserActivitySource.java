package com.djt.jukeanator_engine.domain.useractivity.model;

/**
 * Which UI a recorded {@link UserActivityRecord} originated from.
 */
public enum UserActivitySource {
  /** The Swing/JFC desktop UI on the jukebox itself. */
  SWING_UI,
  /**
   * The Web/Mobile UI when the exact client is unknown: records written before {@link #WEB} and
   * {@link #MOBILE_APP} existed, and queue actions that arrive without an HTTP request (e.g. a
   * command master relays to a slave).
   */
  MOBILE_WEB,
  /** The Web/Mobile UI in a browser (www.jukeanator.com/app/ or a jukebox's own /app/). */
  WEB,
  /** The native Android/iOS app (the Capacitor wrapper around the Web/Mobile UI). */
  MOBILE_APP
}
