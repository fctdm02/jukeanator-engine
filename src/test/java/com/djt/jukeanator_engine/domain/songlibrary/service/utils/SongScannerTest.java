package com.djt.jukeanator_engine.domain.songlibrary.service.utils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import com.djt.jukeanator_engine.domain.songlibrary.dto.AlbumMetadataDto;
import com.djt.jukeanator_engine.domain.songlibrary.exception.SongScanCancelledException;
import com.djt.jukeanator_engine.domain.songlibrary.model.AlbumFolderEntity;
import com.djt.jukeanator_engine.domain.songlibrary.model.ArtistFolderEntity;
import com.djt.jukeanator_engine.domain.songlibrary.model.FolderEntity;
import com.djt.jukeanator_engine.domain.songlibrary.model.GenreFolderEntity;
import com.djt.jukeanator_engine.domain.songlibrary.model.RootFolderEntity;
import com.djt.jukeanator_engine.domain.songlibrary.model.SongFileEntity;
import com.djt.jukeanator_engine.domain.songlibrary.service.ScanProgressMonitor;
import com.djt.jukeanator_engine.domain.songlibrary.service.ScanProgressMonitor.Phase;
import com.djt.jukeanator_engine.domain.songlibrary.service.ScanProgressMonitor.Progress;

/**
 * @author tmyers
 */
public class SongScannerTest {

  private static final Set<String> MP3_ONLY = Set.of(".mp3");

  private DiscogsClientWrapper discogsClientWrapper;
  private MusicBrainzClientWrapper musicBrainzClientWrapper;
  private JAudioTaggerClient jAudioTaggerClient;
  private CoverArtDownloader coverArtDownloader;

  @BeforeEach
  public void setUp() {
    discogsClientWrapper = mock(DiscogsClientWrapper.class);
    musicBrainzClientWrapper = mock(MusicBrainzClientWrapper.class);
    jAudioTaggerClient = mock(JAudioTaggerClient.class);
    coverArtDownloader = mock(CoverArtDownloader.class);
  }

  private SongScanner newScanner(boolean requiresMetadata, boolean useGenre,
      boolean useTopFolderForGenre) {
    return newScanner(requiresMetadata, false, useGenre, useTopFolderForGenre);
  }

  private SongScanner newScanner(boolean requiresMetadata, boolean disableInternetSearch,
      boolean useGenre, boolean useTopFolderForGenre) {
    return new SongScanner(discogsClientWrapper, musicBrainzClientWrapper, jAudioTaggerClient,
        coverArtDownloader, requiresMetadata, disableInternetSearch, useGenre,
        useTopFolderForGenre, MP3_ONLY);
  }

  private void writeFile(Path dir, String filename) throws IOException {
    Files.createDirectories(dir);
    Files.writeString(dir.resolve(filename), "content", StandardCharsets.UTF_8);
  }

  /**
   * A leading dot only makes {@link File#isHidden()} true on Unix-like filesystems. On Windows,
   * hidden-ness is a DOS file attribute, so tests that rely on {@code isHidden()} must set it
   * explicitly to behave the same way on both platforms.
   */
  private void markHidden(Path path) throws IOException {
    if (Files.getFileStore(path).supportsFileAttributeView("dos")) {
      Files.setAttribute(path, "dos:hidden", true);
    }
  }

  // =========================================================================================
  // CONSTRUCTOR VALIDATION
  // =========================================================================================

  @Test
  public void constructorRejectsNullDiscogsClientWrapper() {
    assertThrows(NullPointerException.class, () -> new SongScanner(null, musicBrainzClientWrapper,
        jAudioTaggerClient, coverArtDownloader, false, false, false, false, MP3_ONLY));
  }

  @Test
  public void constructorRejectsNullMusicBrainzClientWrapper() {
    assertThrows(NullPointerException.class, () -> new SongScanner(discogsClientWrapper, null,
        jAudioTaggerClient, coverArtDownloader, false, false, false, false, MP3_ONLY));
  }

  @Test
  public void constructorRejectsNullJAudioTaggerClient() {
    assertThrows(NullPointerException.class, () -> new SongScanner(discogsClientWrapper,
        musicBrainzClientWrapper, null, coverArtDownloader, false, false, false, false, MP3_ONLY));
  }

  @Test
  public void constructorRejectsNullCoverArtDownloader() {
    assertThrows(NullPointerException.class, () -> new SongScanner(discogsClientWrapper,
        musicBrainzClientWrapper, jAudioTaggerClient, null, false, false, false, false, MP3_ONLY));
  }

  @Test
  public void constructorRejectsNullAcceptedExtensions() {
    assertThrows(NullPointerException.class,
        () -> new SongScanner(discogsClientWrapper, musicBrainzClientWrapper, jAudioTaggerClient,
            coverArtDownloader, false, false, false, false, null));
  }

  @Test
  public void constructorRejectsEmptyAcceptedExtensions() {
    assertThrows(IllegalStateException.class,
        () -> new SongScanner(discogsClientWrapper, musicBrainzClientWrapper, jAudioTaggerClient,
            coverArtDownloader, false, false, false, false, Set.of()));
  }

  @Test
  public void getAcceptedSongFileExtensionsReturnsConfiguredSet() {
    SongScanner scanner = newScanner(false, false, false);
    assertEquals(MP3_ONLY, scanner.getAcceptedSongFileExtensions());
  }

  // =========================================================================================
  // SCANNING STRUCTURE
  // =========================================================================================

  @Test
  public void scanFileSystemForSongsBuildsArtistAlbumSongHierarchy(@TempDir Path root)
      throws IOException {

    writeFile(root.resolve("ArtistA/AlbumA"), "ArtistA-01-SongOne.mp3");
    writeFile(root.resolve("ArtistA/AlbumA"), "ArtistA-02-SongTwo.mp3");
    writeFile(root.resolve("ArtistB/AlbumB"), "ArtistB-01-SongThree.mp3");

    SongScanner scanner = newScanner(false, false, false);

    RootFolderEntity result = scanner.scanFileSystemForSongs(root.toString());

    assertNotNull(result);
    List<AlbumFolderEntity> albums = result.getAllAlbums();
    assertEquals(2, albums.size());

    for (AlbumFolderEntity album : albums) {
      assertTrue(album.getParentFolder() instanceof ArtistFolderEntity);
      for (SongFileEntity song : album.getChildSongs()) {
        assertFalse(song.getArtistName().isEmpty());
        assertFalse(song.getSongName().isEmpty());
        assertNotNull(song.getTrackNumber());
      }
    }
  }

  @Test
  public void scanFileSystemForSongsStripsWhitespaceFromRootPath(@TempDir Path root)
      throws IOException {

    writeFile(root.resolve("ArtistA/AlbumA"), "ArtistA-01-SongOne.mp3");

    SongScanner scanner = newScanner(false, false, false);
    RootFolderEntity result = scanner.scanFileSystemForSongs("  " + root.toString() + "  ");

    assertEquals(1, result.getAllAlbums().size());
  }

  @Test
  public void scanFileSystemForSongsSoundtracksAlbumHasNoArtistFolder(@TempDir Path root)
      throws IOException {

    writeFile(root.resolve("Soundtracks/The Wedding Singer"),
        "Stray Cats-01-Rock This Town.mp3");

    SongScanner scanner = newScanner(false, false, false);
    RootFolderEntity result = scanner.scanFileSystemForSongs(root.toString());

    List<AlbumFolderEntity> albums = result.getAllAlbums();
    assertEquals(1, albums.size());

    AlbumFolderEntity album = albums.get(0);
    assertFalse(album.getParentFolder() instanceof ArtistFolderEntity);
    assertEquals("Compilations", album.getParentArtist().getName());
  }

  @Test
  public void scanFileSystemForSongsAlbumDirectlyUnderRootDoesNotCrash(@TempDir Path root)
      throws IOException {

    writeFile(root.resolve("LooseAlbum"), "Some Artist-01-SongOne.mp3");

    SongScanner scanner = newScanner(false, false, false);
    RootFolderEntity result = scanner.scanFileSystemForSongs(root.toString());

    List<AlbumFolderEntity> albums = result.getAllAlbums();
    assertEquals(1, albums.size());
    assertSame(result, albums.get(0).getParentFolder());
  }

  @Test
  public void scanFileSystemForSongsUsesTopFolderAsGenre(@TempDir Path root) throws IOException {

    writeFile(root.resolve("Rock/ArtistA/AlbumA"), "ArtistA-01-SongOne.mp3");
    writeFile(root.resolve("Rock/ArtistB/AlbumB"), "ArtistB-01-SongTwo.mp3");

    SongScanner scanner = newScanner(false, true, true);
    RootFolderEntity result = scanner.scanFileSystemForSongs(root.toString());

    List<AlbumFolderEntity> albums = result.getAllAlbums();
    assertEquals(2, albums.size());

    GenreFolderEntity genre1 = albums.get(0).getParentGenre();
    GenreFolderEntity genre2 = albums.get(1).getParentGenre();

    assertNotNull(genre1);
    assertEquals("Rock", genre1.getName());
    assertSame(genre1, genre2, "both albums should share the same genre folder instance");
  }

  @Test
  public void scanFileSystemForSongsUsesFolderAboveArtistAsGenreWhenNotUsingTopFolder(
      @TempDir Path root) throws IOException {

    // Simple 3-level layout: genre and "folder above the artist" are the same folder, so this
    // matches useTopFolderForGenre=true's own answer for the same layout.
    writeFile(root.resolve("80s/Billy Idol/Vital Idol"), "Billy Idol-01-Rebel Yell.mp3");

    SongScanner scanner = newScanner(false, true, false);
    RootFolderEntity result = scanner.scanFileSystemForSongs(root.toString());

    List<AlbumFolderEntity> albums = result.getAllAlbums();
    assertEquals(1, albums.size());
    assertEquals("80s", albums.get(0).getParentGenre().getName());
  }

  @Test
  public void scanFileSystemForSongsDivergesFromTopFolderWhenThereIsExtraNesting(
      @TempDir Path root) throws IOException {

    // Billboard\60s\Compilations\... and Billboard\70s\Compilations\...: useTopFolderForGenre=true
    // would call this all "Billboard"; false should land one level above the artist (Compilations)
    // instead, i.e. "60s"/"70s" -- Billboard itself stays a plain, untyped pass-through folder.
    writeFile(root.resolve("Billboard/60s/Compilations/1964 Top 100 Hits"),
        "Various-01-SongOne.mp3");
    writeFile(root.resolve("Billboard/70s/Compilations/1977 Top 100 Hits"),
        "Various-01-SongTwo.mp3");

    SongScanner scanner = newScanner(false, true, false);
    RootFolderEntity result = scanner.scanFileSystemForSongs(root.toString());

    List<AlbumFolderEntity> albums = result.getAllAlbums();
    assertEquals(2, albums.size());

    AlbumFolderEntity album60s = albums.stream()
        .filter(a -> a.getName().equals("1964 Top 100 Hits")).findFirst().orElseThrow();
    AlbumFolderEntity album70s = albums.stream()
        .filter(a -> a.getName().equals("1977 Top 100 Hits")).findFirst().orElseThrow();

    assertEquals("60s", album60s.getParentGenre().getName());
    assertEquals("70s", album70s.getParentGenre().getName());
  }

  @Test
  public void scanFileSystemForSongsSharesOneGenreFolderForAlbumsUnderTheSameArtist(
      @TempDir Path root) throws IOException {

    // Two albums sharing the same one-above-artist folder should share the same GenreFolderEntity
    // instance, exactly like useTopFolderForGenre=true's own dedup for repeated genre folders.
    writeFile(root.resolve("Billboard/60s/Compilations/1964 Top 100 Hits"),
        "Various-01-SongOne.mp3");
    writeFile(root.resolve("Billboard/60s/Compilations/1966 Top 100 Hits"),
        "Various-01-SongTwo.mp3");

    SongScanner scanner = newScanner(false, true, false);
    RootFolderEntity result = scanner.scanFileSystemForSongs(root.toString());

    List<AlbumFolderEntity> albums = result.getAllAlbums();
    assertEquals(2, albums.size());
    assertSame(albums.get(0).getParentGenre(), albums.get(1).getParentGenre(),
        "both albums should share the same genre folder instance");
  }

  @Test
  public void scanFileSystemForSongsUsesSoundtracksFolderItselfAsGenreWhenNoArtistLevelExists(
      @TempDir Path root) throws IOException {

    // No artist level at all (the long-standing Soundtracks exemption) -- the Soundtracks folder
    // itself is free to become the genre, matching useTopFolderForGenre=true's own answer.
    writeFile(root.resolve("Soundtracks/Top Gun"), "Various-01-Danger Zone.mp3");

    SongScanner scanner = newScanner(false, true, false);
    RootFolderEntity result = scanner.scanFileSystemForSongs(root.toString());

    List<AlbumFolderEntity> albums = result.getAllAlbums();
    assertEquals(1, albums.size());
    assertEquals("Soundtracks", albums.get(0).getParentGenre().getName());
  }

  @Test
  public void scanFileSystemForSongsFallsBackToNoneWhenLayoutIsFlatWithNoSpareFolderForGenre(
      @TempDir Path root) throws IOException {

    // Root/Artist/Album: the artist folder is a direct child of the root, so there is no folder
    // left to use as genre once "Billy Idol" is claimed as the artist.
    writeFile(root.resolve("Billy Idol/Vital Idol"), "Billy Idol-01-Rebel Yell.mp3");

    SongScanner scanner = newScanner(false, true, false);
    RootFolderEntity result = scanner.scanFileSystemForSongs(root.toString());

    List<AlbumFolderEntity> albums = result.getAllAlbums();
    assertEquals(1, albums.size());
    assertEquals("None", albums.get(0).getParentGenre().getName());
    assertFalse(albums.get(0).hasGenreFolder(), "the album should have no real genre folder");

    // The "None" placeholder must not get an id, so initialize() leaves it out of getGenres() --
    // otherwise SongLibraryServiceImpl's no-genre-folder auto-disable of song-library.use-genre
    // could never trigger after a real scan.
    assertNull(albums.get(0).getParentGenre().getId(), "the None placeholder should have no id");
    result.initialize();
    assertTrue(result.getGenres().isEmpty(),
        "a library with no genre folder should report no genres, got: " + result.getGenres());
  }

  @Test
  public void scanFileSystemForSongsGivesRealGenreFoldersAnIdAndReportsThemAsGenres(
      @TempDir Path root) throws IOException {

    writeFile(root.resolve("Rock/Billy Idol/Vital Idol"), "Billy Idol-01-Rebel Yell.mp3");

    SongScanner scanner = newScanner(false, true, false);
    RootFolderEntity result = scanner.scanFileSystemForSongs(root.toString());

    AlbumFolderEntity album = result.getAllAlbums().get(0);
    assertTrue(album.hasGenreFolder(), "Rock should be a real genre folder");
    assertNotNull(album.getParentGenre().getId(), "a real genre folder should get an id");
    result.initialize();
    assertEquals(1, result.getGenres().size());
    assertEquals("Rock", result.getGenres().iterator().next().getName());
  }

  @Test
  public void scanFileSystemForSongsIgnoresEntireRootWhenMarkerPresent(@TempDir Path root)
      throws IOException {

    writeFile(root.resolve("ArtistA/AlbumA"), "ArtistA-01-SongOne.mp3");
    Files.writeString(root.resolve("ignore.me"), "");

    SongScanner scanner = newScanner(false, false, false);
    RootFolderEntity result = scanner.scanFileSystemForSongs(root.toString());

    assertTrue(result.getAllAlbums().isEmpty());
  }

  @Test
  public void scanFileSystemForSongsIgnoresSubtreeWithMarker(@TempDir Path root)
      throws IOException {

    writeFile(root.resolve("ArtistA/AlbumA"), "ArtistA-01-SongOne.mp3");
    Files.writeString(root.resolve("ArtistA/ignore.me"), "");
    writeFile(root.resolve("ArtistB/AlbumB"), "ArtistB-01-SongTwo.mp3");

    SongScanner scanner = newScanner(false, false, false);
    RootFolderEntity result = scanner.scanFileSystemForSongs(root.toString());

    List<AlbumFolderEntity> albums = result.getAllAlbums();
    assertEquals(1, albums.size());
    assertEquals("AlbumB", albums.get(0).getName());
  }

  @Test
  public void scanFileSystemForSongsSkipsHiddenFoldersAndFiles(@TempDir Path root)
      throws IOException {

    writeFile(root.resolve(".HiddenArtist/AlbumA"), "ArtistA-01-SongOne.mp3");
    markHidden(root.resolve(".HiddenArtist"));
    Path visibleAlbum = root.resolve("ArtistB/AlbumB");
    writeFile(visibleAlbum, "ArtistB-01-SongTwo.mp3");
    Path dsStore = visibleAlbum.resolve(".DS_Store");
    Files.writeString(dsStore, "junk");
    markHidden(dsStore);

    SongScanner scanner = newScanner(false, false, false);
    RootFolderEntity result = scanner.scanFileSystemForSongs(root.toString());

    List<AlbumFolderEntity> albums = result.getAllAlbums();
    assertEquals(1, albums.size());
    assertEquals(1, albums.get(0).getChildSongs().size());
  }

  @Test
  public void scanFileSystemForSongsIgnoresFilesWithUnacceptedExtensionsAndPrunesEmptyFolders(
      @TempDir Path root) throws IOException {

    writeFile(root.resolve("ArtistA/AlbumA"), "ArtistA-01-SongOne.flac");

    SongScanner scanner = newScanner(false, false, false);
    RootFolderEntity result = scanner.scanFileSystemForSongs(root.toString());

    assertTrue(result.getAllAlbums().isEmpty());
    assertTrue(result.getChildFolders().isEmpty(), "non-album folders should be pruned");
  }

  @Test
  public void scanFileSystemForSongsMatchesExtensionsCaseInsensitively(@TempDir Path root)
      throws IOException {

    writeFile(root.resolve("ArtistA/AlbumA"), "ArtistA-01-SongOne.MP3");

    SongScanner scanner = newScanner(false, false, false);
    RootFolderEntity result = scanner.scanFileSystemForSongs(root.toString());

    assertEquals(1, result.getAllAlbums().size());
  }

  @Test
  public void scanFileSystemForSongsHandlesMultiDottedFilenamesAndFallsBackTrackNumber(
      @TempDir Path root) throws IOException {

    writeFile(root.resolve("ArtistA/AlbumA"), "Y.M.C.A..mp3");

    SongScanner scanner = newScanner(false, false, false);
    RootFolderEntity result = scanner.scanFileSystemForSongs(root.toString());

    List<AlbumFolderEntity> albums = result.getAllAlbums();
    assertEquals(1, albums.size());

    SongFileEntity song = albums.get(0).getChildSongs().get(0);
    assertEquals("Unknown", song.getArtistName());
    assertEquals(Integer.valueOf(1), song.getTrackNumber());
  }

  @Test
  public void scanFileSystemForSongsStripsNonPrintableCharactersFromTagValues(@TempDir Path root)
      throws IOException {

    Path albumDir = root.resolve("ArtistA/AlbumA");
    writeFile(albumDir, "ArtistA-01-SongOne.mp3");
    Files.writeString(albumDir.resolve("cover.jpg"), "fake-cover");

    Map<String, String> tags = Map.of(JAudioTaggerClient.RECORD_LABEL, "Chrysalis",
        JAudioTaggerClient.RELEASE_DATE, "1984", JAudioTaggerClient.ARTIST_NAME, "Art\u0001ist",
        JAudioTaggerClient.SONG_NAME, "So\u200bng");
    when(jAudioTaggerClient.getTags(anyString())).thenReturn(tags);

    SongScanner scanner = newScanner(true, false, false);
    RootFolderEntity result = scanner.scanFileSystemForSongs(root.toString());

    SongFileEntity song = result.getAllAlbums().get(0).getChildSongs().get(0);
    assertEquals("Artist", song.getArtistName());
    assertEquals("Song", song.getSongName());
  }

  // =========================================================================================
  // COVER ART / METADATA ENRICHMENT
  // =========================================================================================

  @Test
  public void scanFileSystemForSongsDownloadsCoverArtFromInternetWhenMissing(@TempDir Path root)
      throws IOException {

    writeFile(root.resolve("ArtistA/AlbumA"), "ArtistA-01-SongOne.mp3");

    AlbumMetadataDto metadataDto =
        new AlbumMetadataDto("ArtistA", "AlbumA", "", "", "", "http://example.com/cover.jpg", false, true);
    when(musicBrainzClientWrapper.searchForAlbumMetadata(anyString(), anyString(), anyBoolean(),
        anyInt())).thenReturn(List.of(metadataDto));

    SongScanner scanner = newScanner(false, false, false);
    scanner.scanFileSystemForSongs(root.toString());

    ArgumentCaptor<String> pathCaptor = ArgumentCaptor.forClass(String.class);
    verify(coverArtDownloader).downloadCoverArt(pathCaptor.capture(),
        eq("http://example.com/cover.jpg"));
    assertTrue(pathCaptor.getValue()
        .endsWith(File.separator + "AlbumA" + File.separator + "cover.jpg"));
  }

  @Test
  public void scanFileSystemForSongsWritesMetadataFromEmbeddedTagsWhenValid(@TempDir Path root)
      throws IOException {

    Path albumDir = root.resolve("ArtistA/AlbumA");
    writeFile(albumDir, "ArtistA-01-SongOne.mp3");
    Files.writeString(albumDir.resolve("cover.jpg"), "fake-cover");

    Map<String, String> tags = Map.of(JAudioTaggerClient.RECORD_LABEL, "Chrysalis",
        JAudioTaggerClient.RELEASE_DATE, "1984", JAudioTaggerClient.ARTIST_NAME, "Tag Artist",
        JAudioTaggerClient.SONG_NAME, "Tag Song");
    when(jAudioTaggerClient.getTags(anyString())).thenReturn(tags);

    SongScanner scanner = newScanner(true, false, false);
    RootFolderEntity result = scanner.scanFileSystemForSongs(root.toString());

    AlbumFolderEntity album = result.getAllAlbums().get(0);
    assertTrue(album.hasValidMetadata());
    assertEquals("Tag Artist", album.getChildSongs().get(0).getArtistName());
    assertEquals("Tag Song", album.getChildSongs().get(0).getSongName());

    verify(musicBrainzClientWrapper, never()).searchForAlbumMetadata(anyString(), anyString(),
        anyBoolean(), anyInt());

    List<String> metadataLines = Files.readAllLines(albumDir.resolve("metadata.txt"));
    assertTrue(metadataLines.contains("RecordLabel=Chrysalis"));
    assertTrue(metadataLines.contains("ReleaseDate=1984"));
  }

  @Test
  public void scanFileSystemForSongsFallsBackToInternetForMetadataWhenTagsInsufficient(
      @TempDir Path root) throws IOException {

    Path albumDir = root.resolve("ArtistA/AlbumA");
    writeFile(albumDir, "ArtistA-01-SongOne.mp3");
    Files.writeString(albumDir.resolve("cover.jpg"), "fake-cover");

    when(jAudioTaggerClient.getTags(anyString())).thenReturn(Map.of());

    AlbumMetadataDto internetMetadata =
        new AlbumMetadataDto("ArtistA", "AlbumA", "Atlantic", "1990", "Rock", "", false, false);
    when(musicBrainzClientWrapper.searchForAlbumMetadata(anyString(), anyString(), anyBoolean(),
        anyInt())).thenReturn(List.of(internetMetadata));

    SongScanner scanner = newScanner(true, false, false);
    scanner.scanFileSystemForSongs(root.toString());

    List<String> metadataLines = Files.readAllLines(albumDir.resolve("metadata.txt"));
    assertTrue(metadataLines.contains("RecordLabel=Atlantic"));
    assertTrue(metadataLines.contains("ReleaseDate=1990"));
  }

  @Test
  public void scanFileSystemForSongsContinuesWhenInternetMetadataLookupFails(@TempDir Path root)
      throws IOException {

    writeFile(root.resolve("ArtistA/AlbumA"), "ArtistA-01-SongOne.mp3");
    writeFile(root.resolve("ArtistB/AlbumB"), "ArtistB-01-SongOne.mp3");

    when(musicBrainzClientWrapper.searchForAlbumMetadata(anyString(), anyString(), anyBoolean(),
        anyInt())).thenThrow(new RuntimeException("MusicBrainz web server is currently busy"));

    SongScanner scanner = newScanner(false, false, false);
    RootFolderEntity result = scanner.scanFileSystemForSongs(root.toString());

    assertEquals(2, result.getAllAlbums().size());
  }

  // =========================================================================================
  // legacy ".metadata" file migration
  // =========================================================================================

  @Test
  public void scanFileSystemForSongsMigratesLegacyMetadataFileWhenRequiresMetadataIsTrue(
      @TempDir Path root) throws IOException {

    Path albumDir = root.resolve("ArtistA/AlbumA");
    writeFile(albumDir, "ArtistA-01-SongOne.mp3");
    Files.writeString(albumDir.resolve("cover.jpg"), "fake-cover");
    Files.writeString(albumDir.resolve("metadata.txt"),
        "Genre=\nCoverArtURL=\nReleaseDate=\nRecordLabel=Unknown\nHasExplicit=false",
        StandardCharsets.UTF_8);
    Files.writeString(albumDir.resolve(".metadata"),
        "HasExplicit=false\nReleaseDate=1985\nRecordLabel=Jive\nCoverArtURL=http://example.com/cover.jpg",
        StandardCharsets.UTF_8);

    SongScanner scanner = newScanner(true, false, false);
    RootFolderEntity result = scanner.scanFileSystemForSongs(root.toString());

    AlbumFolderEntity album = result.getAllAlbums().get(0);
    assertTrue(album.hasValidMetadata());
    assertEquals("Jive", album.getRecordLabel());

    List<String> metadataLines = Files.readAllLines(albumDir.resolve("metadata.txt"));
    assertTrue(metadataLines.contains("RecordLabel=Jive"));
    assertTrue(metadataLines.contains("ReleaseDate=1985"));
    assertTrue(metadataLines.contains("CoverArtURL=http://example.com/cover.jpg"));

    // Since the legacy file already produced valid metadata, nothing further should be looked up.
    verify(jAudioTaggerClient, never()).getTags(anyString());
    verifyNoInteractions(discogsClientWrapper, musicBrainzClientWrapper);
  }

  @Test
  public void scanFileSystemForSongsMigratesLegacyMetadataFileEvenWhenRequiresMetadataIsFalse(
      @TempDir Path root) throws IOException {

    Path albumDir = root.resolve("ArtistA/AlbumA");
    writeFile(albumDir, "ArtistA-01-SongOne.mp3");
    Files.writeString(albumDir.resolve("cover.jpg"), "fake-cover");
    Files.writeString(albumDir.resolve("metadata.txt"),
        "Genre=\nCoverArtURL=\nReleaseDate=\nRecordLabel=Unknown\nHasExplicit=false",
        StandardCharsets.UTF_8);
    Files.writeString(albumDir.resolve(".metadata"),
        "HasExplicit=true\nReleaseDate=1985\nRecordLabel=Jive\nCoverArtURL=http://example.com/cover.jpg",
        StandardCharsets.UTF_8);

    SongScanner scanner = newScanner(false, false, false);
    RootFolderEntity result = scanner.scanFileSystemForSongs(root.toString());

    // Even with requiresMetadata=false, the legacy file must still be migrated so that
    // HasExplicit is loaded into memory and enforced -- not just cover art/tag lookups skipped.
    AlbumFolderEntity album = result.getAllAlbums().get(0);
    assertTrue(album.hasExplicit());
    assertEquals("Jive", album.getRecordLabel());

    List<String> metadataLines = Files.readAllLines(albumDir.resolve("metadata.txt"));
    assertTrue(metadataLines.contains("RecordLabel=Jive"));
    assertTrue(metadataLines.contains("HasExplicit=true"));
    assertFalse(metadataLines.contains("RecordLabel=Unknown"));
  }

  // =========================================================================================
  // disableInternetSearch
  // =========================================================================================

  @Test
  public void scanFileSystemForSongsSkipsInternetFallbackWhenDisableInternetSearchIsTrue(
      @TempDir Path root) throws IOException {

    writeFile(root.resolve("ArtistA/AlbumA"), "ArtistA-01-SongOne.mp3");

    SongScanner scanner = newScanner(true, true, false, false);
    scanner.scanFileSystemForSongs(root.toString());

    verifyNoInteractions(discogsClientWrapper, musicBrainzClientWrapper, coverArtDownloader);
  }

  // =========================================================================================
  // ScanProgressMonitor -- progress, stop and cancel
  // =========================================================================================

  @Test
  public void scanFileSystemForSongsReportsDiscoveredAlbumAndSongCounts(@TempDir Path root)
      throws IOException {

    writeFile(root.resolve("ArtistA/AlbumA"), "ArtistA-01-SongOne.mp3");
    writeFile(root.resolve("ArtistA/AlbumA"), "ArtistA-02-SongTwo.mp3");
    writeFile(root.resolve("ArtistB/AlbumB"), "ArtistB-01-SongThree.mp3");

    List<Progress> reports = new ArrayList<>();
    SongScanner scanner = newScanner(false, true, false, false);
    scanner.scanFileSystemForSongs(root.toString(), new ScanProgressMonitor(reports::add));

    Progress last = reports.get(reports.size() - 1);
    assertEquals(Phase.PROCESSING, last.phase());
    assertEquals(2, last.albumsFound());
    assertEquals(3, last.songsFound());
    assertEquals(2, last.albumsProcessed());
    assertTrue(reports.stream().anyMatch(p -> p.phase() == Phase.DISCOVERING));
  }

  @Test
  public void scanFileSystemForSongsStopDuringDiscoveryKeepsAlbumsFoundSoFar(@TempDir Path root)
      throws IOException {

    writeFile(root.resolve("ArtistA/AlbumA"), "ArtistA-01-SongOne.mp3");
    writeFile(root.resolve("ArtistB/AlbumB"), "ArtistB-01-SongTwo.mp3");

    AtomicReference<ScanProgressMonitor> monitorRef = new AtomicReference<>();
    ScanProgressMonitor monitor = new ScanProgressMonitor(progress -> {
      if (progress.phase() == Phase.DISCOVERING && progress.albumsFound() == 1) {
        monitorRef.get().requestStop();
      }
    });
    monitorRef.set(monitor);

    SongScanner scanner = newScanner(true, false, false);
    RootFolderEntity result = scanner.scanFileSystemForSongs(root.toString(), monitor);

    // Whichever artist folder was listed first is kept, fully processed; the other is never
    // visited, and the slow tag/internet lookups are skipped for the kept album.
    List<AlbumFolderEntity> albums = result.getAllAlbums();
    assertEquals(1, albums.size());
    assertNotNull(albums.get(0).getId());
    assertNotNull(albums.get(0).getChildSongs().get(0).getId());
    verifyNoInteractions(jAudioTaggerClient, discogsClientWrapper, musicBrainzClientWrapper,
        coverArtDownloader);
  }

  @Test
  public void scanFileSystemForSongsStopDuringProcessingSkipsLookupsForRemainingAlbums(
      @TempDir Path root) throws IOException {

    writeFile(root.resolve("ArtistA/AlbumA"), "ArtistA-01-SongOne.mp3");
    writeFile(root.resolve("ArtistB/AlbumB"), "ArtistB-01-SongTwo.mp3");

    AtomicReference<ScanProgressMonitor> monitorRef = new AtomicReference<>();
    ScanProgressMonitor monitor = new ScanProgressMonitor(progress -> {
      if (progress.phase() == Phase.PROCESSING && progress.albumsProcessed() == 1) {
        monitorRef.get().requestStop();
      }
    });
    monitorRef.set(monitor);

    SongScanner scanner = newScanner(false, false, false);
    RootFolderEntity result = scanner.scanFileSystemForSongs(root.toString(), monitor);

    // Both albums are kept, but only the first one got an internet lookup.
    assertEquals(2, result.getAllAlbums().size());
    verify(musicBrainzClientWrapper, times(1)).searchForAlbumMetadata(anyString(), anyString(),
        anyBoolean(), anyInt());
  }

  @Test
  public void scanFileSystemForSongsThrowsWhenCancelled(@TempDir Path root) throws IOException {

    writeFile(root.resolve("ArtistA/AlbumA"), "ArtistA-01-SongOne.mp3");
    writeFile(root.resolve("ArtistB/AlbumB"), "ArtistB-01-SongTwo.mp3");

    AtomicReference<ScanProgressMonitor> monitorRef = new AtomicReference<>();
    ScanProgressMonitor monitor = new ScanProgressMonitor(progress -> {
      if (progress.albumsFound() == 1) {
        monitorRef.get().requestCancel();
      }
    });
    monitorRef.set(monitor);

    SongScanner scanner = newScanner(false, false, false);

    assertThrows(SongScanCancelledException.class,
        () -> scanner.scanFileSystemForSongs(root.toString(), monitor));
    verifyNoInteractions(musicBrainzClientWrapper, coverArtDownloader);
  }

  @Test
  public void searchInternetForAlbumMetadataStillWorksWhenDisableInternetSearchIsTrue() {

    AlbumMetadataDto dto = new AlbumMetadataDto("Artist", "Album", "Label", "2000", "Rock", "", false, false);
    when(musicBrainzClientWrapper.searchForAlbumMetadata("Artist", "Album", false, 3))
        .thenReturn(List.of(dto));

    SongScanner scanner = newScanner(false, true, false, false);
    List<AlbumMetadataDto> results = scanner.searchInternetForAlbumMetadata("Artist", "Album", 3);

    assertEquals(1, results.size());
    assertSame(dto, results.get(0));
  }

  @Test
  public void downloadCoverArtStillDelegatesWhenDisableInternetSearchIsTrue() {

    SongScanner scanner = newScanner(false, true, false, false);
    scanner.downloadCoverArt("/path/to/cover.jpg", "http://example.com/x.jpg");

    verify(coverArtDownloader).downloadCoverArt("/path/to/cover.jpg", "http://example.com/x.jpg");
  }

  // =========================================================================================
  // searchInternetForAlbumMetadata / downloadCoverArt
  // =========================================================================================

  @Test
  public void searchInternetForAlbumMetadataReturnsMusicBrainzResultsWithoutQueryingDiscogs() {

    AlbumMetadataDto dto = new AlbumMetadataDto("Artist", "Album", "Label", "2000", "Rock", "", false, false);
    when(musicBrainzClientWrapper.searchForAlbumMetadata("Artist", "Album", false, 3))
        .thenReturn(List.of(dto));

    SongScanner scanner = newScanner(false, false, false);
    List<AlbumMetadataDto> results = scanner.searchInternetForAlbumMetadata("Artist", "Album", 3);

    assertEquals(1, results.size());
    assertSame(dto, results.get(0));
    verify(discogsClientWrapper, never()).searchForAlbumMetadata(anyString(), anyString(), anyInt());
  }

  @Test
  public void searchInternetForAlbumMetadataFallsBackToDiscogsWhenMusicBrainzEmptyAndApiKeyValid() {

    when(musicBrainzClientWrapper.searchForAlbumMetadata("Artist", "Album", false, 3))
        .thenReturn(List.of());
    when(discogsClientWrapper.hasValidApiKey()).thenReturn(true);

    AlbumMetadataDto dto = new AlbumMetadataDto("Artist", "Album", "Label", "2000", "Rock", "", false, false);
    when(discogsClientWrapper.searchForAlbumMetadata("Artist", "Album", 3)).thenReturn(List.of(dto));

    SongScanner scanner = newScanner(false, false, false);
    List<AlbumMetadataDto> results = scanner.searchInternetForAlbumMetadata("Artist", "Album", 3);

    assertEquals(1, results.size());
    assertSame(dto, results.get(0));
  }

  @Test
  public void searchInternetForAlbumMetadataDoesNotQueryDiscogsWithoutValidApiKey() {

    when(musicBrainzClientWrapper.searchForAlbumMetadata("Artist", "Album", false, 3))
        .thenReturn(List.of());
    when(discogsClientWrapper.hasValidApiKey()).thenReturn(false);

    SongScanner scanner = newScanner(false, false, false);
    List<AlbumMetadataDto> results = scanner.searchInternetForAlbumMetadata("Artist", "Album", 3);

    assertTrue(results.isEmpty());
    verify(discogsClientWrapper, never()).searchForAlbumMetadata(anyString(), anyString(), anyInt());
  }

  @Test
  public void searchInternetForAlbumMetadataOverloadUsesParentFolderNameAndDefaultLimit(
      @TempDir Path root) {

    FolderEntity parentFolder = new FolderEntity(new RootFolderEntity(root.toString()), "SomeArtist");
    AlbumFolderEntity album = new AlbumFolderEntity(parentFolder, "SomeAlbum");

    when(musicBrainzClientWrapper.searchForAlbumMetadata("SomeArtist", "SomeAlbum", false, 3))
        .thenReturn(List.of());
    when(discogsClientWrapper.hasValidApiKey()).thenReturn(false);

    SongScanner scanner = newScanner(false, false, false);
    List<AlbumMetadataDto> results = scanner.searchInternetForAlbumMetadata(album);

    assertTrue(results.isEmpty());
    verify(musicBrainzClientWrapper).searchForAlbumMetadata("SomeArtist", "SomeAlbum", false, 3);
  }

  @Test
  public void downloadCoverArtDelegatesToCoverArtDownloader() {

    SongScanner scanner = newScanner(false, false, false);
    scanner.downloadCoverArt("/path/to/cover.jpg", "http://example.com/x.jpg");

    verify(coverArtDownloader).downloadCoverArt("/path/to/cover.jpg", "http://example.com/x.jpg");
  }

  // =========================================================================================
  // FULL FIXTURE INTEGRATION TEST
  // =========================================================================================

  @Test
  public void scanFileSystemForSongsAgainstRealFixtureFiles() throws IOException {

    // STEP 1: ARRANGE
    DiscogsClientWrapper discogsClientWrapper =
        DiscogsClientWrapperTest.createDiscogsClientWrapper();
    MusicBrainzClientWrapper musicBrainzClientWrapper = new MusicBrainzClientWrapper();
    JAudioTaggerClient jAudioTaggerClient = new JAudioTaggerClient();
    CoverArtDownloader coverArtDownloader = new CoverArtDownloader();
    boolean requiresMetadata = true;
    boolean disableInternetSearch = false;
    boolean useGenre = true;
    boolean useTopFolderForGenre = true;
    Set<String> acceptedSongFileExtensions = Set.of(".mp3");
    SongScanner songScanner = new SongScanner(discogsClientWrapper, musicBrainzClientWrapper,
        jAudioTaggerClient, coverArtDownloader, requiresMetadata, disableInternetSearch, useGenre,
        useTopFolderForGenre, acceptedSongFileExtensions);
    String rootPath =
        "src/test/resources/com/djt/jukeanator_engine/domain/songlibrary/service/utils/SongScannerTest/RequireMetadataUseGenreTopFolder/";


    // STEP 2: ACT
    RootFolderEntity root = songScanner.scanFileSystemForSongs(rootPath);


    // STEP 3: ASSERT
    assertNotNull(root, "root was null");
    List<AlbumFolderEntity> albums = root.getAllAlbums();
    assertNotNull(root, "albums was null");
    assertFalse(albums.isEmpty(), "albums expected to be non-empty");

    for (AlbumFolderEntity album : albums) {
      for (SongFileEntity song : album.getChildSongs()) {

        System.out.println("artistName: " + song.getArtistName() + ", songName: "
            + song.getSongName() + ", trackNumber: " + song.getTrackNumber());
        assertFalse(song.getArtistName().isEmpty(), "song artist name expected to be non-empty");
        assertFalse(song.getSongName().isEmpty(), "song name expected to be non-empty");
        assertFalse(song.getTrackNumber().equals(Integer.valueOf(0)),
            "track number expected to be non-zero");
      }
    }
  }
}
