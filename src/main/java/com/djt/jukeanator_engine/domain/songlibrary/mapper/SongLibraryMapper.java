package com.djt.jukeanator_engine.domain.songlibrary.mapper;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import com.djt.jukeanator_engine.domain.songlibrary.dto.AlbumDto;
import com.djt.jukeanator_engine.domain.songlibrary.dto.ArtistDto;
import com.djt.jukeanator_engine.domain.songlibrary.dto.GenreDto;
import com.djt.jukeanator_engine.domain.songlibrary.dto.SongDto;
import com.djt.jukeanator_engine.domain.songlibrary.model.AlbumFolderEntity;
import com.djt.jukeanator_engine.domain.songlibrary.model.ArtistFolderEntity;
import com.djt.jukeanator_engine.domain.songlibrary.model.ArtistFromSongEntity;
import com.djt.jukeanator_engine.domain.songlibrary.model.GenreFolderEntity;
import com.djt.jukeanator_engine.domain.songlibrary.model.MediaType;
import com.djt.jukeanator_engine.domain.songlibrary.model.SongFileEntity;

/**
 * @author tmyers
 */
public final class SongLibraryMapper {

  public static GenreDto toGenreDto(GenreFolderEntity genreEntity, List<Integer> albumIds,
      Integer numPlays) {

    return toGenreDto(genreEntity, albumIds, numPlays, MediaType.AUDIO);
  }

  public static GenreDto toGenreDto(GenreFolderEntity genreEntity, List<Integer> albumIds,
      Integer numPlays, MediaType mediaType) {

    return new GenreDto(genreEntity.getId(), genreEntity.getName(), albumIds, numPlays, mediaType);
  }

  public static List<ArtistDto> toArtistDtoList(Collection<ArtistFolderEntity> artistEntities) {
    return toArtistDtoList(artistEntities, null);
  }

  /**
   * @param genreName when given, only the artist's albums in this genre feed the returned DTOs'
   *        {@code albums} lists -- an artist credited on both videos and karaoke (one shared
   *        entity, see {@link ArtistFromSongEntity}) would otherwise carry both genres' albums
   *        into a single-genre listing, e.g. showing "Karaoke, Videos" while browsing Videos alone
   */
  public static List<ArtistDto> toArtistDtoList(Collection<ArtistFolderEntity> artistEntities,
      String genreName) {

    List<ArtistDto> artistDtos = new ArrayList<>();
    for (ArtistFolderEntity artistEntity : artistEntities) {

      artistDtos.add(toArtistDto(artistEntity, genreName));
    }
    return artistDtos;
  }

  public static ArtistDto toArtistDto(ArtistFolderEntity artistEntity) {
    return toArtistDto(artistEntity, null);
  }

  /** @param genreName see {@link #toArtistDtoList(Collection, String)}; null keeps every album. */
  public static ArtistDto toArtistDto(ArtistFolderEntity artistEntity, String genreName) {

    List<AlbumFolderEntity> albums = artistEntity.getAlbums().stream()
        .filter(album -> genreName == null
            || genreName.equalsIgnoreCase(album.getParentGenre().getName()))
        .sorted(Comparator
            .comparing(AlbumFolderEntity::getNumPlays, Comparator.nullsFirst(Integer::compareTo))
            .reversed())
        .toList();

    // An album of videos or karaoke can hold thousands of songs, so only the artist's own are given.
    Map<Integer, List<SongFileEntity>> creditedSongsByAlbumId =
        artistEntity instanceof ArtistFromSongEntity artistFromSong
            && artistFromSong.getCreditedSongs() != null
                ? artistFromSong.getCreditedSongs().stream()
                    .collect(Collectors.groupingBy(song -> song.getAlbum().getId()))
                : null;

    List<AlbumDto> albumDtos = new ArrayList<>();
    for (AlbumFolderEntity album : albums) {

      if (creditedSongsByAlbumId != null) {
        List<SongFileEntity> songs = creditedSongsByAlbumId.get(album.getId());
        albumDtos.add(toAlbumDto(album.getParentArtist(), album, songs)
            .withMatchedSongIds(songs.stream().map(SongFileEntity::getId).toList()));
        continue;
      }

      AlbumDto albumDto = toAlbumDto(artistEntity, album);
      List<Integer> creditedSongIds = getCreditedSongIdsOnOtherArtistsAlbum(artistEntity, album);
      albumDtos.add(
          creditedSongIds.isEmpty() ? albumDto : albumDto.withMatchedSongIds(creditedSongIds));
    }

    // The "None" placeholder genre (genre mode off, or no genre folder) has no id: no genre then.
    GenreFolderEntity genre = artistEntity.getParentGenre();
    String resolvedGenreName = genre != null && genre.getId() != null ? genre.getName() : null;

    return new ArtistDto(artistEntity.getId(), artistEntity.getName(),
        coverArtPath(artistEntity, albums, genreName), artistEntity.getAlbumCount(),
        artistEntity.getSongCount(), artistEntity.getNumPlays(), albumDtos, resolvedGenreName);
  }

  /**
   * {@link ArtistFolderEntity#getCoverArtPath()} picks across the artist's whole catalog (every
   * genre it has albums in), so it can hand back art for a genre other than the one being browsed
   * -- e.g. a Karaoke compilation's cover while looking at Videos. When {@code genreName} narrows
   * the artist to one genre, pick from {@code albums} (already filtered to it, highest-played
   * first) instead, mirroring the entity's own "most-played non-compilation album, else the first"
   * rule but within that genre alone.
   */
  private static String coverArtPath(ArtistFolderEntity artistEntity,
      List<AlbumFolderEntity> albums, String genreName) {

    if (genreName == null) {
      return artistEntity.getCoverArtPath();
    }
    return albums.stream().filter(album -> !album.isCompilation()).findFirst()
        .or(() -> albums.stream().findFirst())
        .map(AlbumFolderEntity::getCoverArtPath)
        .orElseGet(artistEntity::getCoverArtPath);
  }

  /**
   * Same as {@link #toArtistDto(ArtistFolderEntity)} but each album has an empty {@code songs} list
   * (its {@code songNumPlays} is still the album's total), for lightweight artist listings such as
   * the Web UI's Artists Hot Here View All screen, which shows only the artist's name, genre and
   * first album's cover.
   */
  public static ArtistDto toArtistSummaryDto(ArtistFolderEntity artistEntity) {

    ArtistDto full = toArtistDto(artistEntity);
    List<AlbumDto> albumSummaries = full.albums().stream()
        .map(a -> new AlbumDto(a.genreId(), a.genreName(), a.artistId(), a.artistName(),
            a.albumId(), a.albumName(), a.hasExplicit(), a.recordLabel(), a.releaseDate(),
            a.coverArtPath(), a.isCompilation(), a.songNumPlays(), List.of()))
        .toList();
    return new ArtistDto(full.artistId(), full.artistName(), full.coverArtPath(),
        full.albumCount(), full.songCount(), full.numPlays(), albumSummaries, full.genreName());
  }

  /**
   * For an album that belongs to a different artist folder (e.g. a "Compilations" soundtrack that
   * an {@link ArtistFromSongEntity} is merely credited on), returns the ids of the tracks credited
   * to {@code artist}, so the album detail opened from that artist's view can list just those.
   * Returns an empty list for the artist's own albums, which list every track.
   */
  private static List<Integer> getCreditedSongIdsOnOtherArtistsAlbum(ArtistFolderEntity artist,
      AlbumFolderEntity album) {

    if (album.getParentArtist().getName().equalsIgnoreCase(artist.getName())) {
      return List.of();
    }
    return album.getChildSongs().stream()
        .filter(song -> artist.getName().equalsIgnoreCase(song.getArtistName()))
        .map(SongFileEntity::getId).toList();
  }

  public static List<AlbumDto> toAlbumDtoList(Collection<AlbumFolderEntity> albumEntities) {

    List<AlbumDto> albumDtos = new ArrayList<>();
    for (AlbumFolderEntity albumEntity : albumEntities) {

      ArtistFolderEntity artist = albumEntity.getParentArtist();

      albumDtos.add(toAlbumDto(artist, albumEntity));
    }
    return albumDtos;
  }

  public static List<AlbumDto> toAlbumDtoList(ArtistFolderEntity artist,
      Collection<AlbumFolderEntity> albumEntities) {

    List<AlbumDto> albumDtos = new ArrayList<>();
    for (AlbumFolderEntity albumEntity : albumEntities) {

      albumDtos.add(toAlbumDto(artist, albumEntity));
    }
    return albumDtos;
  }

  public static AlbumDto toAlbumDto(AlbumFolderEntity albumEntity) {

    ArtistFolderEntity artist = albumEntity.getParentArtist();
    return toAlbumDto(artist, albumEntity);
  }

  /**
   * Same as {@link #toAlbumDto(AlbumFolderEntity)} but with an empty {@code songs} list
   * ({@code songNumPlays} is still the album's total), for lightweight album listings.
   */
  public static AlbumDto toAlbumSummaryDto(AlbumFolderEntity albumEntity) {

    AlbumDto full = toAlbumDto(albumEntity);
    return new AlbumDto(full.genreId(), full.genreName(), full.artistId(), full.artistName(),
        full.albumId(), full.albumName(), full.hasExplicit(), full.recordLabel(),
        full.releaseDate(), full.coverArtPath(), full.isCompilation(), full.songNumPlays(),
        List.of());
  }

	public static AlbumDto toAlbumDto(ArtistFolderEntity artist, AlbumFolderEntity albumEntity) {

		return toAlbumDto(artist, albumEntity, albumEntity.getChildSongs());
	}

	private static AlbumDto toAlbumDto(ArtistFolderEntity artist, AlbumFolderEntity albumEntity,
			Collection<SongFileEntity> songEntities) {

		List<SongDto> songs = SongLibraryMapper.toSongDtoList(artist, albumEntity, songEntities);

		int songNumPlays = 0;
		for (SongDto song : songs) {
			songNumPlays = songNumPlays + song.numPlays();
		}

		return new AlbumDto(albumEntity.getParentGenre().getId(), albumEntity.getParentGenre().getName(),
				artist.getId(), artist.getName(), albumEntity.getId(), albumEntity.getName(), albumEntity.hasExplicit(),
				albumEntity.getRecordLabel(), albumEntity.getReleaseDate().toString(), albumEntity.getCoverArtPath(),
				albumEntity.isCompilation(), Integer.valueOf(songNumPlays), songs);
	}

  public static List<SongDto> toSongDtoList(Collection<SongFileEntity> songEntities) {

    List<SongDto> songDtos = new ArrayList<>();
    for (SongFileEntity songEntity : songEntities) {

      AlbumFolderEntity album = songEntity.getAlbum();
      ArtistFolderEntity artist = album.getParentArtist();

      songDtos.add(toSongDto(artist, album, songEntity));
    }
    return songDtos;
  }

  public static List<SongDto> toSongDtoList(ArtistFolderEntity artist, AlbumFolderEntity album,
      Collection<SongFileEntity> songEntities) {

    List<SongDto> songDtos = new ArrayList<>();
    for (SongFileEntity songEntity : songEntities) {

      songDtos.add(toSongDto(artist, album, songEntity));
    }
    return songDtos;
  }

  public static SongDto toSongDto(SongFileEntity songEntity) {

    AlbumFolderEntity album = songEntity.getAlbum();
    ArtistFolderEntity artist = album.getParentArtist();

    return SongLibraryMapper.toSongDto(artist, album, songEntity);
  }

  public static SongDto toSongDto(ArtistFolderEntity artist, AlbumFolderEntity album,
      SongFileEntity songEntity) {

    // RootFolderEntity.initialize() builds artistsMap keyed by name, adding ArtistFromSongEntity
    // instances first. When a regular ArtistFolderEntity shares a name with an ArtistFromSongEntity
    // (which happens whenever artist names appear in song filenames), the two have different
    // id values and the ArtistFolderEntity ends up absent from artistsMap. Using
    // the ArtistFromSongEntity's ID here keeps the artistId in the DTO consistent with what
    // getArtistById can actually resolve.
    Integer artistId = artist.getId();
    // Use the song's embedded artist name for lookup if present; otherwise fall back to the folder
    // artist's name. This ensures we get the ID that artistsMap actually holds — which may be the
    // ArtistFromSongEntity's ID rather than the ArtistFolderEntity's ID when both share a name.
    String lookupName =
        songEntity.getArtistName() != null ? songEntity.getArtistName() : artist.getName();
    MediaType mediaType = songEntity.getMediaType();
    ArtistFromSongEntity artistFromSong = mediaType.hasPicture()
        ? album.getRootFolder().getMediaArtist(lookupName)
        : album.getRootFolder().getArtistFromSong(lookupName);
    if (artistFromSong != null) {
      artistId = artistFromSong.getId();
    }

    return new SongDto(album.getParentGenre().getId(),
        album.getParentGenre().getName(), artistId,
        songEntity.getArtistName(), album.getId(), album.getName(),
        album.getCoverArtPath(), songEntity.getId(), songEntity.getSongName(),
        songEntity.getTrackNumber(), songEntity.getNumPlays(), mediaType);
  }
}