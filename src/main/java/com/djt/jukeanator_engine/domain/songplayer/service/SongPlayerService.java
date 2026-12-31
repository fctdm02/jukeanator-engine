package com.djt.jukeanator_engine.domain.songplayer.service;

import com.djt.jukeanator_engine.config.settings.ApplicationSettingsChangedEvent;
import com.djt.jukeanator_engine.domain.common.aop.PublicServiceMethod;
import com.djt.jukeanator_engine.domain.songlibrary.dto.SongDto;
import com.djt.jukeanator_engine.domain.songplayer.dto.SongPlaybackStatusDto;
import com.djt.jukeanator_engine.domain.songqueue.event.MultipleSongsAddedToQueueEvent;
import com.djt.jukeanator_engine.domain.songqueue.event.SongAddedToQueueEvent;

/**
 * @author tmyers
 */
public interface SongPlayerService {

  // Every method below takes locationId as its first parameter -- standalone/slave instances have
  // exactly one location (their own) and always execute locally; the master instance forwards to
  // whichever location owns the request over the existing SlaveCommandGateway/ws-slave channel
  // (see SongPlayerServiceMasterImpl -- unlike SongQueueServiceImpl, the real, hardware-backed
  // SongPlayerServiceImpl is never constructed on master at all, since its constructor has real
  // side effects (spinning up a VLC/Winamp process); the two implementations stay separate
  // classes, selected by the same NotMasterModeCondition/app.mode=master conditional pattern
  // already used for repository-type selection elsewhere).
  /**
   *
   * @return
   */
  @PublicServiceMethod
  SongDto getNowPlayingSong(Integer locationId);

  /**
   *
   * @return
   */
  @PublicServiceMethod
  SongPlaybackStatusDto getPlaybackStatus(Integer locationId);

  /**
   * The file of the song now playing on this instance's own player, for Stream to Device (see
   * {@link SongStreamService}). Public so the audio endpoint, which authenticates with a stream
   * token instead of a JWT, can call it; it is not exposed over REST by itself.
   *
   * @return the song's path, or null when nothing is playing or there is no local player (master)
   */
  @PublicServiceMethod
  String getNowPlayingSongPath(Integer locationId);

  /**
   * Who sings the karaoke song now playing on this instance's own player, for Stream to Device.
   *
   * @return the name, or null when none was given or there is no local player (master)
   */
  @PublicServiceMethod
  String getNowPlayingSingerName(Integer locationId);

  /**
   *
   */
  void playNextTrack(Integer locationId);

  /**
   *
   */
  void pause(Integer locationId);

  /**
   *
   */
  void stop(Integer locationId);

  /**
   * Prevents the player from dequeuing and playing any further songs. Any song currently playing is
   * stopped immediately. Has no effect if the queue is already locked.
   */
  void lockQueue(Integer locationId);

  /**
   * Releases a previous {@link #lockQueue(Integer)} and resumes normal queue processing. Has no
   * effect if the queue is not currently locked.
   */
  void unlockQueue(Integer locationId);

  /**
   * Starts queue processing (and the end-of-track watchdog) if it has not been started yet. When the
   * Swing UI is enabled, playback is deferred until the UI has finished initializing, so that the
   * media player is not competing with UI startup on underpowered machines (which can leave Winamp
   * unresponsive). Has no effect if playback has already been started.
   */
  void startPlayback();

  /**
   * 
   * @param event
   */
  @PublicServiceMethod
  void handleSongAddedToQueueEvent(SongAddedToQueueEvent event);

  /**
   * 
   * @param event
   */
  @PublicServiceMethod
  void handleMultipleSongsAddedToQueueEvent(MultipleSongsAddedToQueueEvent event);

  /**
   * Applies {@code song-player} volume changes saved by the Settings screen (player, master and
   * line-in volume). The other song-player settings need a restart.
   *
   * @param event the saved setting paths and values
   */
  @PublicServiceMethod
  void handleApplicationSettingsChangedEvent(ApplicationSettingsChangedEvent event);
}
