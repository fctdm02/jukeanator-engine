package com.djt.jukeanator_engine.domain.songlibrary.model;

/**
 * A karaoke song from the "Karaoke" genre folder: a {@code .zip} holding an MP3 and its CDG lyrics,
 * an {@code .mp3} with a {@code .cdg} of the same name beside it, or a video file.
 */
public class KaraokeVideoSongFileEntity extends VideoSongFileEntity {
  private static final long serialVersionUID = 1L;

  public KaraokeVideoSongFileEntity() {}

  public KaraokeVideoSongFileEntity(AlbumFolderEntity parentAlbum, String name) {
    super(parentAlbum, name);
  }

  @Override
  public MediaType getMediaType() {
    return MediaType.KARAOKE;
  }
}
