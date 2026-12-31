package com.djt.jukeanator_engine.domain.songlibrary.model;

/**
 * What a library entry is played as. Everything is {@link #AUDIO} except what is found in the two
 * top-level genre folders named {@value #VIDEOS_FOLDER} and {@value #KARAOKE_FOLDER}; see
 * {@code docs/VideoKaraoke.md}.
 */
public enum MediaType {

  AUDIO, VIDEO, KARAOKE;

  public static final String VIDEOS_FOLDER = "Videos";
  public static final String KARAOKE_FOLDER = "Karaoke";

  /** Whether playing it shows a picture. */
  public boolean hasPicture() {
    return this != AUDIO;
  }

  /** What the files of a folder directly in the music folder are (its name's case is ignored). */
  public static MediaType forTopFolder(String folderName) {
    if (VIDEOS_FOLDER.equalsIgnoreCase(folderName)) {
      return VIDEO;
    }
    if (KARAOKE_FOLDER.equalsIgnoreCase(folderName)) {
      return KARAOKE;
    }
    return AUDIO;
  }
}
