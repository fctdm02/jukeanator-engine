package com.djt.jukeanator_engine.domain.videokaraoke;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;
import com.djt.jukeanator_engine.config.AppProperties;
import com.djt.jukeanator_engine.domain.location.model.LocationEntity;
import com.djt.jukeanator_engine.domain.location.service.LocationService;
import com.djt.jukeanator_engine.domain.songlibrary.dto.AlbumDto;
import com.djt.jukeanator_engine.domain.songlibrary.dto.ArtistDto;
import com.djt.jukeanator_engine.domain.songlibrary.dto.GenreDto;
import com.djt.jukeanator_engine.domain.songlibrary.dto.GenreTotalsDto;
import com.djt.jukeanator_engine.domain.songlibrary.dto.ScanRequest;
import com.djt.jukeanator_engine.domain.songlibrary.dto.SearchResultDto;
import com.djt.jukeanator_engine.domain.songlibrary.dto.SongDto;
import com.djt.jukeanator_engine.domain.songlibrary.model.MediaType;
import com.djt.jukeanator_engine.domain.songlibrary.model.RootFolderEntity;
import com.djt.jukeanator_engine.domain.songlibrary.model.SongFileEntity;
import com.djt.jukeanator_engine.domain.songlibrary.repository.SongLibraryRepositoryFileSystemImpl;
import com.djt.jukeanator_engine.domain.songlibrary.service.ScanProgressMonitor;
import com.djt.jukeanator_engine.domain.songlibrary.service.SongLibraryServiceImpl;
import com.djt.jukeanator_engine.domain.songlibrary.service.utils.CoverArtDownloader;
import com.djt.jukeanator_engine.domain.songlibrary.service.utils.DiscogsClientWrapper;
import com.djt.jukeanator_engine.domain.songlibrary.service.utils.JAudioTaggerClient;
import com.djt.jukeanator_engine.domain.songlibrary.service.utils.MusicBrainzClientWrapper;
import com.djt.jukeanator_engine.domain.songlibrary.service.utils.SongScanner;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.ApplicationEventPublisher;

/** The two genre folders next to music, with real folders and the real scanner. */
class VideoKaraokeLibraryTest {

  private static final String DISC = "Karaoke/Sound Choice/SC2000 Series/2000/SC2002/";

  @TempDir
  Path tempDir;

  private Path music;
  private String dataDir;
  private boolean enabled = true;
  private boolean topFolderIsGenre = true;
  private final MusicBrainzClientWrapper musicBrainz = mock(MusicBrainzClientWrapper.class);
  private SongLibraryServiceImpl library;

  @BeforeEach
  void setUp() throws Exception {
    music = Files.createDirectory(tempDir.toRealPath().resolve("music"));
    dataDir = Files.createDirectory(tempDir.resolve("data")).toString();
    file("Country/Patsy Cline/Greatest Hits/Patsy Cline - 01 - Crazy.mp3");
    file("Country/Patsy Cline/Greatest Hits/cover.jpg");
    file("Rock/Toto/Toto IV/Toto - 01 - Africa.mp3");
    file("Rock/Toto/Toto IV/cover.jpg");
  }

  private void addVideosAndKaraoke() throws IOException {
    file(DISC + "SC2002-04 - Patsy Cline - Crazy.zip");
    file(DISC + "SC2002-07 - Cassidy, Eva - Over The Rainbow.zip");
    file(DISC + "cover.jpg");
    file("Karaoke/Loose/Discs/Cher  Baby Don't Go.mp3");
    file("Karaoke/Loose/Discs/Cher  Baby Don't Go.cdg");
    file("Karaoke/Loose/Discs/Cher  No Lyrics.mp3");
    file("videos/Compilations/Misc/Toto - Africa.mkv");
    file("videos/Compilations/Misc/Toto - Rosanna.MP4");
    file("videos/Compilations/Misc/readme.txt");
    file("videos/Compilations/Misc/Toto - 01 - Hold The Line.mp3");
  }

  @Test
  void scan_readsNamesAndKeepsNesting() throws Exception {

    addVideosAndKaraoke();
    scan();
    RootFolderEntity root = library.getSongLibraryRoot(1);

    assertThat(root.getMediaSongs()).extracting(song -> song.getMediaType() + "|"
        + song.getAlbum().getName() + "|" + song.getTrackNumber() + "|" + song.getArtistName()
        + "|" + song.getSongName()).containsExactlyInAnyOrder(
            "KARAOKE|SC2002|4|Patsy Cline|Crazy",
            "KARAOKE|SC2002|7|Eva Cassidy|Over The Rainbow",
            "KARAOKE|Discs|1|Cher|Baby Don't Go",
            "VIDEO|Misc|1|Toto|Africa",
            "VIDEO|Misc|2|Toto|Rosanna");
    assertThat(root.getMediaAlbums()).allMatch(album -> album.isCompilation());
    assertThat(root.getMediaArtists()).extracting(artist -> artist.getName())
        .containsExactlyInAnyOrder("Patsy Cline", "Eva Cassidy", "Cher", "Toto");
    assertThat(library.getVideoKaraokeTypes(1))
        .containsExactly(MediaType.VIDEO, MediaType.KARAOKE);
    verifyNoInteractions(musicBrainz);
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void music_isTheSameWithAndWithoutThem(boolean topFolder) throws Exception {

    topFolderIsGenre = topFolder;
    scan();
    playEverything();
    List<Object> before = everythingAboutMusic();
    assertThat(library.getVideoKaraokeTypes(1)).isEmpty();

    addVideosAndKaraoke();
    scan();
    playEverything();

    assertThat(everythingAboutMusic()).isEqualTo(before);
  }

  @Test
  void search_findsThemOnlyWhenAskedTo() throws Exception {

    addVideosAndKaraoke();
    scan();

    SearchResultDto music = library.getMusicBySearch(1, "toto");
    assertThat(music.songs()).extracting(SongDto::mediaType).containsOnly(MediaType.AUDIO);

    SearchResultDto found = library.getVideoKaraokeBySearch(1, "toto", 0, 0, 0);
    assertThat(found.songs()).extracting(SongDto::songName)
        .containsExactlyInAnyOrder("Africa", "Rosanna");
    assertThat(found.artists()).hasSize(1);
    assertThat(library.getArtistById(1, found.artists().get(0).artistId()).albums())
        .singleElement().satisfies(album -> assertThat(album.songs()).hasSize(2));
    assertThat(found.songs().get(0).artistId()).isEqualTo(found.artists().get(0).artistId());
    assertThat(library.getVideoKaraokeSearchTotals(1, "toto").numSongs()).isEqualTo(2);

    // Only the artist's own songs of a disc are listed.
    SearchResultDto patsy = library.getVideoKaraokeBySearch(1, "patsy", 0, 0, 0);
    assertThat(patsy.songs()).extracting(SongDto::songName).containsExactly("Crazy");
    assertThat(patsy.artists().get(0).albums().get(0).songs()).hasSize(1);
  }

  @Test
  void genres_areListedAndBrowsable() throws Exception {

    addVideosAndKaraoke();
    scan();

    assertThat(library.getGenres(1)).extracting(GenreDto::mediaType)
        .containsExactlyInAnyOrder(MediaType.AUDIO, MediaType.AUDIO, MediaType.VIDEO,
            MediaType.KARAOKE);
    assertThat(library.getGenreTotals(1, "Karaoke")).isEqualTo(new GenreTotalsDto(3, 2, 3));
    assertThat(library.getGenreMusicByTitle(1, "Karaoke").songs())
        .extracting(SongDto::songName)
        .containsExactly("Baby Don't Go", "Crazy", "Over The Rainbow");
    assertThat(library.getGenreMusicByTitle(1, "Videos").artists()).hasSize(1);
  }

  /**
   * An artist credited on both videos and karaoke is one shared entity (see
   * {@code ArtistFromSongEntity}); browsing one genre must not leak the other genre's albums into
   * the artist's row.
   */
  @Test
  void anArtistInBothGenres_onlyShowsTheGenreBeingBrowsed() throws Exception {

    addVideosAndKaraoke();
    file(DISC + "SC2002-99 - Toto - Hold The Line.zip");
    scan();

    ArtistDto totoInVideos = library.getGenreMusicByTitle(1, "Videos").artists().stream()
        .filter(a -> a.artistName().equals("Toto")).findFirst().orElseThrow();
    assertThat(totoInVideos.albums()).extracting(AlbumDto::genreName).containsOnly("videos");

    ArtistDto totoInKaraoke = library.getGenreMusicByTitle(1, "Karaoke").artists().stream()
        .filter(a -> a.artistName().equals("Toto")).findFirst().orElseThrow();
    assertThat(totoInKaraoke.albums()).extracting(AlbumDto::genreName).containsOnly("Karaoke");

    // The cover art shown for the artist's row must also come from the genre being browsed, not
    // whichever album the shared entity happens to pick across its whole catalog.
    String videoAlbumCover = totoInVideos.albums().get(0).coverArtPath();
    String karaokeAlbumCover = totoInKaraoke.albums().get(0).coverArtPath();
    assertThat(videoAlbumCover).isNotEqualTo(karaokeAlbumCover);
    assertThat(totoInVideos.coverArtPath()).isEqualTo(videoAlbumCover);
    assertThat(totoInKaraoke.coverArtPath()).isEqualTo(karaokeAlbumCover);

    // Clicking into the artist from one genre (Artist Detail screen) must not pull in the other
    // genre's albums or cover art either.
    ArtistDto detailFromVideos = library.getArtistById(1, totoInVideos.artistId(), "videos");
    assertThat(detailFromVideos.albums()).extracting(AlbumDto::genreName).containsOnly("videos");
    assertThat(detailFromVideos.coverArtPath()).isEqualTo(videoAlbumCover);

    ArtistDto detailFromKaraoke = library.getArtistById(1, totoInKaraoke.artistId(), "Karaoke");
    assertThat(detailFromKaraoke.albums()).extracting(AlbumDto::genreName).containsOnly("Karaoke");
    assertThat(detailFromKaraoke.coverArtPath()).isEqualTo(karaokeAlbumCover);

    // Reached with no genre context (e.g. Search, Hot Here), the artist's whole catalog still
    // shows, exactly as before this fix.
    ArtistDto fullCatalog = library.getArtistById(1, totoInVideos.artistId());
    assertThat(fullCatalog.albums()).extracting(AlbumDto::genreName)
        .containsExactlyInAnyOrder("videos", "Karaoke");
  }

  @Test
  void afterALicenseOrPlayerChange_theyAreHidden_withoutAScan() throws Exception {

    addVideosAndKaraoke();
    scan();
    enabled = false;

    assertThat(library.getVideoKaraokeTypes(1)).isEmpty();
    assertThat(library.getGenres(1)).extracting(GenreDto::genreName)
        .containsExactlyInAnyOrder("Country", "Rock");
    assertThat(library.getVideoKaraokeBySearch(1, "toto", 0, 0, 0).songs()).isEmpty();
    assertThat(library.getVideoKaraokeSearchTotals(1, "toto").numSongs()).isZero();
    assertThat(library.getGenreMusicByTitle(1, "Karaoke").songs()).isEmpty();
  }

  @Test
  void whenOff_theFoldersAreSkipped_andTheirPlayCountsKept() throws Exception {

    addVideosAndKaraoke();
    scan();
    media("Crazy").setNumPlays(5);

    enabled = false;
    library.scanFileSystemForSongs(new ScanProgressMonitor());
    assertThat(library.getSongLibraryRoot(1).getMediaSongs()).isEmpty();
    assertThat(library.getSongLibraryRoot(1).getSongs()).hasSize(2);

    enabled = true;
    library.scanFileSystemForSongs(new ScanProgressMonitor());
    assertThat(media("Crazy").getNumPlays()).isEqualTo(5);
  }

  @Test
  void aReloadedLibrary_isTheSame() throws Exception {

    addVideosAndKaraoke();
    scan();
    SongFileEntity crazy = media("Crazy");

    SongLibraryServiceImpl reloaded = newService();
    SongFileEntity again =
        reloaded.getSongLibraryRoot(1).getSongById(crazy.getAlbum().getId(), crazy.getId());
    assertThat(again.getNaturalIdentity()).isEqualTo(crazy.getNaturalIdentity());
    assertThat(again.getMediaType()).isEqualTo(MediaType.KARAOKE);
    assertThat(reloaded.getSongLibraryRoot(1).getSongByPath(crazy.getNaturalIdentity()))
        .isSameAs(again);
    assertThat(reloaded.getGenres(1)).hasSize(4);
  }

  @Test
  void filesThatCannotBeInAnAlbum_doNotLoseTheOthers() throws Exception {

    addVideosAndKaraoke();
    file("videos/Loose - Video.mkv");
    file("videos/Compilations/Beside - Albums.mkv");
    scan();

    assertThat(library.getSongLibraryRoot(1).getMediaSongs()).hasSize(5);
  }

  // ── Fixtures ────────────────────────────────────────────────────────────

  private void file(String path) throws IOException {
    Path file = music.resolve(path);
    Files.createDirectories(file.getParent());
    Files.createFile(file);
  }

  private SongFileEntity media(String songName) {
    return library.getSongLibraryRoot(1).getMediaSongs().stream()
        .filter(song -> song.getSongName().equals(songName)).findFirst().orElseThrow();
  }

  private void playEverything() {
    RootFolderEntity root = library.getSongLibraryRoot(1);
    root.getSongs().forEach(song -> song.setNumPlays(2));
    root.getMediaSongs().forEach(song -> song.setNumPlays(9));
  }

  /** Names only: ids are handed out in the order files are found. */
  private List<Object> everythingAboutMusic() {
    return List.of(names(library.getMusicByPopularity(1)), names(library.getMusicByTitle(1)),
        names(library.getMusicBySearch(1, "a")), names(library.getMusicBySearch(1, "crazy")),
        library.getSearchTotals(1, "a"), library.getSongsWithPlaysCount(1),
        names(library.getPopularPage(1, "songs", 0, 50)),
        names(library.getPopularPage(1, "artists", 0, 50)),
        names(library.getPopularPage(1, "albums", 0, 50)),
        library.getArtists(1).stream().map(artist -> artist.artistName()).sorted().toList(),
        library.getAlbums(1).stream().map(album -> album.albumName()).sorted().toList(),
        library.browseAlbums(1, null, "title", 0).stream().map(a -> a.albumName()).toList(),
        library.getSongLibraryRoot(1).getSongs().size());
  }

  private static List<String> names(SearchResultDto result) {
    return java.util.stream.Stream.of(
        result.songs().stream().map(s -> "s:" + s.artistName() + "/" + s.songName()),
        result.artists().stream().map(a -> "a:" + a.artistName() + a.songCount() + a.numPlays()),
        result.albums().stream().map(a -> "b:" + a.albumName() + a.songNumPlays()))
        .flatMap(s -> s).sorted().toList();
  }

  private void scan() throws Exception {
    library = newService();
    library.scanFileSystemForSongs(new ScanRequest(music.toString()), new ScanProgressMonitor());
  }

  private SongLibraryServiceImpl newService() {
    AppProperties appProperties = new AppProperties();
    appProperties.setDataDir(dataDir);
    appProperties.setMode("standalone");
    LocationService locationService = mock(LocationService.class);
    when(locationService.getOrCreateOwnLocation(any()))
        .thenReturn(new LocationEntity(1, "Test Location", null, null, "hash"));
    SongScanner scanner = new SongScanner(mock(DiscogsClientWrapper.class), musicBrainz,
        new JAudioTaggerClient(), mock(CoverArtDownloader.class), false, false, true,
        topFolderIsGenre, Set.of(".mp3"));
    scanner.setVideoKaraokeEnabled(() -> enabled);
    scanner.setAcceptedVideoFileExtensions(Set.of(".mkv", ".mp4"));
    SongLibraryServiceImpl service = new SongLibraryServiceImpl(appProperties,
        new SongLibraryRepositoryFileSystemImpl(dataDir), locationService, scanner, 100,
        mock(ApplicationEventPublisher.class));
    service.setVideoKaraokeEnabled(() -> enabled);
    return service;
  }
}
