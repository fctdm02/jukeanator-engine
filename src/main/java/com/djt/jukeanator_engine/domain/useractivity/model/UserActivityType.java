package com.djt.jukeanator_engine.domain.useractivity.model;

/**
 * The kind of user interaction a {@link UserActivityRecord} captures. The
 * {@code TAB_NAVIGATION}/{@code PAGE_NAVIGATION}/{@code SEARCH_RESULT_CLICK} types are
 * Swing/JFC-only (see {@link UserActivitySource#SWING_UI}); {@code SEARCH_QUERY} and the
 * {@code ARTIST_VIEWED}/{@code ALBUM_VIEWED}/{@code GENRE_VIEWED} types are recorded for the Swing UI and the Web/Mobile UI; {@code HOME_VIEWED},
 * {@code SIGN_IN} and {@code ACCOUNT_REGISTERED} are Web/Mobile only (see {@code
 * WebActivityInterceptor}); the {@code QUEUE_*} types are recorded for every UI.
 */
public enum UserActivityType {
  TAB_NAVIGATION,
  PAGE_NAVIGATION,
  SEARCH_QUERY,
  SEARCH_RESULT_CLICK,
  ARTIST_VIEWED,
  ALBUM_VIEWED,
  GENRE_VIEWED,
  QUEUE_SONG_ADDED,
  QUEUE_PRIORITY_SONG_ADDED,
  QUEUE_SONG_REMOVED,
  QUEUE_SONG_MOVED_UP,
  QUEUE_SONG_MOVED_DOWN,
  QUEUE_FLUSHED,
  HOME_VIEWED,
  SIGN_IN,
  ACCOUNT_REGISTERED
}
