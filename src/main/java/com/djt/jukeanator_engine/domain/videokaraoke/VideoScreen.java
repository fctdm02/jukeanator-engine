package com.djt.jukeanator_engine.domain.videokaraoke;

import com.djt.jukeanator_engine.domain.songlibrary.dto.SongDto;
import java.awt.Canvas;

/** The jukebox's screen for videos and karaoke lyrics; the kiosk UI provides it. */
@FunctionalInterface
public interface VideoScreen {

  /**
   * Called just before a video or karaoke song starts, on the song queue thread.
   *
   * @return the component VLC draws on, or null to play the song without a picture
   */
  Canvas prepare(SongDto song);
}
