package com.djt.jukeanator_engine.domain.songlibrary.model;

import java.time.Year;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import com.djt.jukeanator_engine.domain.common.exception.EntityAlreadyExistsException;
import com.djt.jukeanator_engine.domain.common.exception.EntityDoesNotExistException;

public class AlbumFolderEntity extends FolderEntity implements LibraryItem {
  private static final long serialVersionUID = 1L;

  public static final String METADATA_FILENAME = "metadata.txt";
  public static final String LEGACY_METADATA_FILENAME = ".metadata";
  public static final String COVER_ART_FILENAME = "cover.jpg";
  public static final String JPG_EXTENSION = ".jpg";

  private AlbumCoverArtFileEntity coverArt;
  private AlbumMetaDataFileEntity metaData;
  private Set<SongFileEntity> childSongs = new TreeSet<SongFileEntity>();

  private transient GenreFolderEntity parentGenre;
  private transient Year releaseDate;
  private transient Boolean isCompilation; // Returns true if there are at least 2 songs where the
                                           // song artist (that is embedded in the song filename)
                                           // are different from one another

  public AlbumFolderEntity() {}

  public AlbumFolderEntity(FolderEntity parentFolder, String name) {
    super(parentFolder, name);
  }

  public AlbumCoverArtFileEntity getCoverArt() {
    return this.coverArt;
  }

  public AlbumMetaDataFileEntity getMetaData() {
    return this.metaData;
  }

  @Override
  public Integer getNumPlays() {

    int numPlays = 0;
    for (SongFileEntity childSong : childSongs) {

      numPlays = numPlays + childSong.getNumPlays();
    }
    return Integer.valueOf(numPlays);
  }

  /**
   * Whether this album is from the "Videos" or "Karaoke" genre folder. Such an album holds only
   * videos or only karaoke songs, never music, so its first song decides.
   */
  public boolean isVideoOrKaraoke() {
    return !childSongs.isEmpty()
        && childSongs.iterator().next().getMediaType() != MediaType.AUDIO;
  }

  public boolean addChildSong(SongFileEntity childSong) throws EntityAlreadyExistsException {
    return addChild(childSongs, childSong, this);
  }

  public List<SongFileEntity> getChildSongs() {

    return childSongs.stream().sorted(Comparator.comparing(SongFileEntity::getTrackNumber,
        Comparator.nullsLast(Integer::compareTo))).toList();
  }

  public SongFileEntity getChildSong(Integer id)
      throws EntityDoesNotExistException {

    for (SongFileEntity childSong : childSongs) {
      if (childSong.getId().equals(id)) {
        return childSong;
      }
    }
    throw new EntityDoesNotExistException(
        "Child Song with id: [" + id + "] not found in [" + this.getNaturalIdentity() + "].");
  }

  public SongFileEntity getChildSongByName(String name) throws EntityDoesNotExistException {

    for (SongFileEntity childSong : childSongs) {
      if (childSong.getName().equals(name)) {
        return childSong;
      }
    }
    throw new EntityDoesNotExistException(
        "Child Song with name: [" + name + "] not found in [" + this.getNaturalIdentity() + "].");
  }

  public ArtistFolderEntity getParentArtist() {

    FolderEntity parentFolder = this.getParentFolder();
    while (parentFolder instanceof RootFolderEntity == false) {

      if (parentFolder instanceof ArtistFolderEntity) {
        return (ArtistFolderEntity) parentFolder;
      } else {
        parentFolder = parentFolder.getParentFolder();
      }
    }
    ArtistFolderEntity dummyArtist = new ArtistFolderEntity(parentFolder, "Compilations");
    dummyArtist.setId(999999);
    return dummyArtist;
  }

  @Override
  public GenreFolderEntity getParentGenre() {

    if (parentGenre == null) {

      FolderEntity parentFolder = this.getParentFolder();
      while (parentFolder instanceof RootFolderEntity == false) {

        if (parentFolder instanceof GenreFolderEntity) {
          parentGenre = (GenreFolderEntity) parentFolder;
          break;
        } else {
          parentFolder = parentFolder.getParentFolder();
        }
      }
      if (parentGenre == null) {
        parentGenre = new GenreFolderEntity(parentFolder, "None");
      }
    }
    return parentGenre;
  }

  /**
   * Whether this album sits under a real {@link GenreFolderEntity} in the folder tree, as opposed
   * to {@link #getParentGenre()}'s detached "None" placeholder (which is never a child of any
   * folder, and so is not a real, addressable genre -- see
   * {@code docs/TopFoldersForGenreAndNonGenreMode.md}).
   */
  public boolean hasGenreFolder() {

    FolderEntity parentFolder = this.getParentFolder();
    while (parentFolder != null && parentFolder instanceof RootFolderEntity == false) {
      if (parentFolder instanceof GenreFolderEntity) {
        return true;
      }
      parentFolder = parentFolder.getParentFolder();
    }
    return false;
  }

  public boolean hasValidCoverArt() {
    return this.coverArt.isValid();
  }

  public boolean hasValidMetadata() {
    return this.metaData.isValid();
  }

  /**
   * If a legacy ".metadata" file (from the prior version of the application) exists in this
   * album's folder, it takes priority over metadata.txt: its values are read and used to
   * overwrite metadata.txt (and this entity's in-memory fields).
   *
   * @return true if a legacy file was found and applied, false otherwise
   */
  public boolean applyLegacyMetadataIfPresent() {
    return this.metaData.applyLegacyMetadataIfPresent();
  }

  public void createCoverArtEntity() {
    this.coverArt = new AlbumCoverArtFileEntity(this, COVER_ART_FILENAME);
  }

  public void createMetadataEntity() {
    this.metaData = new AlbumMetaDataFileEntity(this, METADATA_FILENAME);
  }

  /** False for an album with no metadata at all -- nothing marks it explicit. */
  public boolean hasExplicit() {
    return this.metaData != null && this.metaData.hasExplicit();
  }

  public String getRecordLabel() {
    return this.metaData.getRecordLabel();
  }

  @Override
  public Year getReleaseDate() {

    if (releaseDate == null) {

      String strReleaseDate = this.metaData.getReleaseDate();

      try {
        if (strReleaseDate == null || strReleaseDate.isEmpty()) {
          releaseDate = Year.parse("1950");
        } else {
          releaseDate = Year.parse(strReleaseDate);
        }
      } catch (Exception e) {
        try {
          // Legacy release dates were stored as a full date (e.g. 1993-12-14) rather than a
          // bare year.
          releaseDate = Year.parse(strReleaseDate, DateTimeFormatter.ISO_LOCAL_DATE);
        } catch (Exception e2) {
          try {
            // Some legacy release dates were stored as e.g. "Jun 15, 1999" instead.
            releaseDate = Year.parse(strReleaseDate,
                DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH));
          } catch (Exception e3) {
            System.err.println(
                "Could not parse release date: " + strReleaseDate + " into Year: " + e.getMessage());
            releaseDate = Year.parse("1950");
          }
        }
      }
    }
    return releaseDate;
  }

  public void setReleaseDate(Year year) {

    if (year != null) {
      this.metaData.setReleaseDate(year.toString());
      this.getMetaData().writeMetadataToFileSystem();
    }
  }

  @Override
  public String getTitle() {
    return this.getName();
  }

  public String getCoverArtPath() {
    return this.coverArt.getNaturalIdentity();
  }

  public Boolean isCompilation() {

    // Karaoke discs and video folders never belong to one artist, even when every song happens to
    // be by the same one: the folder above them is a series or a label, not an artist.
    if (isVideoOrKaraoke()) {
      return Boolean.TRUE;
    }

    if (this.isCompilation == null) {

      List<SongFileEntity> songs = getChildSongs();
      Set<String> uniqueArtists = new java.util.HashSet<>();
      for (SongFileEntity song : songs) {

        String artist = song.getArtistName();
        if (artist != null && !artist.trim().isBlank() && !artist.equalsIgnoreCase("Unknown")) {
          uniqueArtists.add(artist.trim().toLowerCase());
        }
      }

      if (uniqueArtists.size() >= 2) {
        this.isCompilation = Boolean.TRUE;
      } else {
        this.isCompilation = Boolean.FALSE;
      }
    }
    return this.isCompilation;
  }

  /**
   * Post-processes child songs to guarantee sequential track numbers if anomalies are found, and
   * detects whether this album functions as a compilation.
   */
  public void postProcessSongs() {
    List<SongFileEntity> songs = getChildSongs();
    if (songs.isEmpty()) {
      this.isCompilation = Boolean.FALSE;
      return;
    }

    boolean reassignTracks = false;
    Set<Integer> seenTracks = new java.util.HashSet<>();
    Set<String> uniqueArtists = new java.util.HashSet<>();

    int expectedTrack = 1;

    for (SongFileEntity song : songs) {
      Integer track = song.getTrackNumber();

      // Condition check for Item #1: duplicate or non-consecutive tracking
      if (track == null || seenTracks.contains(track) || track.intValue() != expectedTrack) {
        reassignTracks = true;
      }
      if (track != null) {
        seenTracks.add(track);
      }
      expectedTrack++;

      // Condition check for Item #2: capture artist names safely
      String artist = song.getArtistName();
      if (artist != null && !artist.trim().isBlank() && !artist.equalsIgnoreCase("Unknown")) {
        uniqueArtists.add(artist.trim().toLowerCase());
      }
    }

    // Item #1 Execution: Re-assign consecutive track numbers based on current sort index
    if (reassignTracks) {
      for (int i = 0; i < songs.size(); i++) {
        songs.get(i).setTrackNumber(Integer.valueOf(i + 1));
      }
    }

    // Item #2 Execution: Flag compilation if at least 2 distinct artists are found
    if (uniqueArtists.size() >= 2) {
      this.isCompilation = Boolean.TRUE;
    } else {
      this.isCompilation = Boolean.FALSE;
    }
  }
}
