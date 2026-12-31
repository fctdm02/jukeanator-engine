package com.djt.jukeanator_engine.domain.songlibrary.model;

/** A video file from the "Videos" genre folder. */
public class VideoSongFileEntity extends SongFileEntity {
  private static final long serialVersionUID = 1L;

  public VideoSongFileEntity() {}

  public VideoSongFileEntity(AlbumFolderEntity parentAlbum, String name) {
    super(parentAlbum, name);
  }

  @Override
  public MediaType getMediaType() {
    return MediaType.VIDEO;
  }
}
