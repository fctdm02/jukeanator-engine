package com.djt.jukeanator_engine.domain.songplayer.config;

import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;
import com.djt.jukeanator_engine.domain.common.utils.OperatingSystemDetector;
import com.djt.jukeanator_engine.domain.common.utils.OperatingSystemDetector.OSType;
import jakarta.annotation.PostConstruct;

@Validated
@ConfigurationProperties(prefix = "song-player")
public class SongPlayerProperties {

  private String playerType = "vlc";
  private String winampExePath = "C:\\\\Program Files (x86)\\\\Winamp\\\\winamp.exe";
  private int winampIpcTimeoutMs = 2000;
  private int winampStallSeconds = 15;
  private int playerVolume = 75;
  private int masterVolume = 75;

  // LINE IN MUSIC (MUTUALLY EXCLUSIVE TO BACKGROUND MUSIC), WILL BE ON WHEN NOTHING IN THE QUEUE
  private boolean enableLineInOnSilence = false; // mutually exclusive with enable-background-music
  private String preferredMixerName = "Line In";
  private int lineInVolume = 75;

  // VLC-ONLY DSP EQUALIZER (10 fixed libVLC bands: 60/170/310/600/1K/3K/6K/12K/14K/16K Hz)
  // Defaults to the EqualizerPresets.VLC_DEFAULT curve (bass & treble boost)
  private boolean equalizerEnabled = true;
  private double equalizerPreamp = EqualizerPresets.VLC_DEFAULT.preamp();
  private List<Double> equalizerBands = new ArrayList<>(EqualizerPresets.VLC_DEFAULT.bands());

  // WINAMP-ONLY EQUALIZER (10 fixed bands: 70/180/320/600/1K/3K/6K/12K/14K/16K Hz, +/-12 dB)
  // Separate from VLC's, so each player keeps its own curve
  private boolean winampEqualizerEnabled = true;
  private double winampEqualizerPreamp = EqualizerPresets.WINAMP_DEFAULT.preamp();
  private List<Double> winampEqualizerBands =
      new ArrayList<>(EqualizerPresets.WINAMP_DEFAULT.bands());

  // VLC-ONLY VOLUME NORMALIZATION (libVLC's normvol audio filter)
  private boolean volumeNormalizationEnabled = false;

  // STREAM TO DEVICE (Professional license only; off unless the administrator turns it on)
  private boolean enableStreamToDevice = false;
  private int maxConcurrentStreams = 1; // devices, not users

  /**
   * Winamp is Windows-only. A {@code player-type: winamp} inherited from the bundled default or a
   * config copied from a Windows install is corrected to {@code vlc} here, once, right after
   * binding -- so every reader (the Settings screen, the player factory, startup logging) sees the
   * player type that will actually be used, instead of a stale "winamp" that would silently never
   * apply.
   */
  @PostConstruct
  void normalizePlayerTypeForOperatingSystem() {
    if ("winamp".equals(playerType)
        && OperatingSystemDetector.getOperatingSystem() != OSType.WINDOWS) {
      playerType = "vlc";
    }
  }

  /**
   * An earlier version's Settings screen saved the preamp as an extra first value of
   * {@code equalizer-bands} instead of as {@code equalizer-preamp}, which shifted every band after
   * a restart. Such a list is split up here; the next save writes it correctly.
   */
  @PostConstruct
  void repairEqualizerBandsWithLeadingPreamp() {
    if (equalizerBands.size() == 11) {
      equalizerPreamp = equalizerBands.get(0);
      equalizerBands = new ArrayList<>(equalizerBands.subList(1, 11));
    }
  }

  public String getPlayerType() {
    return playerType;
  }

  public void setPlayerType(String playerType) {
    this.playerType = playerType;
  }

  public String getWinampExePath() {
    return winampExePath;
  }

  public void setWinampExePath(String winampExePath) {
    this.winampExePath = winampExePath;
  }

  public int getWinampIpcTimeoutMs() {
    return winampIpcTimeoutMs;
  }

  public void setWinampIpcTimeoutMs(int winampIpcTimeoutMs) {
    this.winampIpcTimeoutMs = winampIpcTimeoutMs;
  }

  public int getWinampStallSeconds() {
    return winampStallSeconds;
  }

  public void setWinampStallSeconds(int winampStallSeconds) {
    this.winampStallSeconds = winampStallSeconds;
  }

  public int getPlayerVolume() {
    return playerVolume;
  }

  public void setPlayerVolume(int playerVolume) {
    this.playerVolume = playerVolume;
  }

  public int getMasterVolume() {
    return masterVolume;
  }

  public void setMasterVolume(int masterVolume) {
    this.masterVolume = masterVolume;
  }

  public boolean isEnableLineInOnSilence() {
    return enableLineInOnSilence;
  }

  public void setEnableLineInOnSilence(boolean enableLineInOnSilence) {
    this.enableLineInOnSilence = enableLineInOnSilence;
  }

  public String getPreferredMixerName() {
    return preferredMixerName;
  }

  public void setPreferredMixerName(String preferredMixerName) {
    this.preferredMixerName = preferredMixerName;
  }
  
  public int getLineInVolume() {
    return lineInVolume;
  }

  public void setLineInVolume(int lineInVolume) {
    this.lineInVolume = lineInVolume;
  }

  public boolean isEqualizerEnabled() {
    return equalizerEnabled;
  }

  public void setEqualizerEnabled(boolean equalizerEnabled) {
    this.equalizerEnabled = equalizerEnabled;
  }

  public double getEqualizerPreamp() {
    return equalizerPreamp;
  }

  public void setEqualizerPreamp(double equalizerPreamp) {
    this.equalizerPreamp = equalizerPreamp;
  }

  /** The 10 fixed libVLC band gains in dB, in {@link #getEqualizerBands()} order. */
  public List<Double> getEqualizerBands() {
    return equalizerBands;
  }

  public void setEqualizerBands(List<Double> equalizerBands) {
    this.equalizerBands = new ArrayList<>(equalizerBands);
  }

  public boolean isWinampEqualizerEnabled() {
    return winampEqualizerEnabled;
  }

  public void setWinampEqualizerEnabled(boolean winampEqualizerEnabled) {
    this.winampEqualizerEnabled = winampEqualizerEnabled;
  }

  public double getWinampEqualizerPreamp() {
    return winampEqualizerPreamp;
  }

  public void setWinampEqualizerPreamp(double winampEqualizerPreamp) {
    this.winampEqualizerPreamp = winampEqualizerPreamp;
  }

  /** Winamp's 10 fixed band gains in dB, lowest frequency first. */
  public List<Double> getWinampEqualizerBands() {
    return winampEqualizerBands;
  }

  public void setWinampEqualizerBands(List<Double> winampEqualizerBands) {
    this.winampEqualizerBands = new ArrayList<>(winampEqualizerBands);
  }

  /** Winamp's equalizer settings, whichever player is in use. */
  public EqualizerSettings winampEqualizer() {
    return new EqualizerSettings(winampEqualizerEnabled, winampEqualizerPreamp,
        winampEqualizerBands);
  }

  /** The equalizer settings that apply to the given {@code player-type}. */
  public EqualizerSettings equalizerFor(String playerType) {
    return "winamp".equals(playerType) ? winampEqualizer()
        : new EqualizerSettings(equalizerEnabled, equalizerPreamp, equalizerBands);
  }

  public boolean isVolumeNormalizationEnabled() {
    return volumeNormalizationEnabled;
  }

  public void setVolumeNormalizationEnabled(boolean volumeNormalizationEnabled) {
    this.volumeNormalizationEnabled = volumeNormalizationEnabled;
  }

  public boolean isEnableStreamToDevice() {
    return enableStreamToDevice;
  }

  public void setEnableStreamToDevice(boolean enableStreamToDevice) {
    this.enableStreamToDevice = enableStreamToDevice;
  }

  public int getMaxConcurrentStreams() {
    return maxConcurrentStreams;
  }

  public void setMaxConcurrentStreams(int maxConcurrentStreams) {
    this.maxConcurrentStreams = maxConcurrentStreams;
  }
}
