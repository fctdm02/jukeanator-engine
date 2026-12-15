package com.jukeanator.app.streamplayer;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * The native Stream to Device player's log: the last {@link #MAX} lines, each starting with the
 * time (HH:mm:ss). The Web UI merges it into Settings &gt; Stream log and Send Log to Server.
 */
final class StreamPlayerLog {

  private static final int MAX = 150;
  private static final ArrayDeque<String> ENTRIES = new ArrayDeque<>();

  private StreamPlayerLog() {
  }

  static synchronized void add(String message) {
    String time = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
    ENTRIES.addLast(time + " " + message);
    while (ENTRIES.size() > MAX) {
      ENTRIES.removeFirst();
    }
  }

  static synchronized List<String> entries() {
    return new ArrayList<>(ENTRIES);
  }

  static synchronized void clear() {
    ENTRIES.clear();
  }
}
