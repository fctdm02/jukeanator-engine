package com.djt.jukeanator_engine.domain.cdripper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import javax.imageio.ImageIO;
import org.jaudiotagger.audio.AudioFile;
import org.jaudiotagger.audio.AudioFileIO;
import org.jaudiotagger.audio.mp3.MP3AudioHeader;
import org.jaudiotagger.tag.FieldKey;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.ApplicationEventPublisher;
import com.djt.jukeanator_engine.config.AppProperties;
import com.djt.jukeanator_engine.domain.cdripper.drive.CdDrives;
import com.djt.jukeanator_engine.domain.cdripper.drive.LinuxCdDrives;
import com.djt.jukeanator_engine.domain.cdripper.drive.WindowsCdDrives;
import com.djt.jukeanator_engine.domain.cdripper.dto.AddRippedAlbumRequest;
import com.djt.jukeanator_engine.domain.cdripper.dto.AddRippedAlbumResult;
import com.djt.jukeanator_engine.domain.cdripper.dto.AlbumLocationDto;
import com.djt.jukeanator_engine.domain.cdripper.dto.RippedTrackDto;
import com.djt.jukeanator_engine.domain.cdripper.exception.CdRipCancelledException;
import com.djt.jukeanator_engine.domain.cdripper.exception.CdRipperException;
import com.djt.jukeanator_engine.domain.cdripper.model.DiscToc;
import com.djt.jukeanator_engine.domain.cdripper.model.TocTrack;
import com.djt.jukeanator_engine.domain.cdripper.service.CdRipperService;
import com.djt.jukeanator_engine.domain.cdripper.service.CdRipperServiceImpl;
import com.djt.jukeanator_engine.domain.cdripper.service.RipMonitor;
import com.djt.jukeanator_engine.domain.cdripper.service.utils.LibraryNames;
import com.djt.jukeanator_engine.domain.common.utils.OperatingSystemDetector;
import com.djt.jukeanator_engine.domain.common.utils.OperatingSystemDetector.OSType;
import com.djt.jukeanator_engine.domain.location.model.LocationEntity;
import com.djt.jukeanator_engine.domain.location.service.LocationService;
import com.djt.jukeanator_engine.domain.songlibrary.config.SongLibraryProperties;
import com.djt.jukeanator_engine.domain.songlibrary.dto.DiscReleaseDto;
import com.djt.jukeanator_engine.domain.songlibrary.dto.ScanRequest;
import com.djt.jukeanator_engine.domain.songlibrary.model.AlbumFolderEntity;
import com.djt.jukeanator_engine.domain.songlibrary.model.SongFileEntity;
import com.djt.jukeanator_engine.domain.songlibrary.repository.SongLibraryRepository;
import com.djt.jukeanator_engine.domain.songlibrary.repository.SongLibraryRepositoryFileSystemImpl;
import com.djt.jukeanator_engine.domain.songlibrary.service.ScanProgressMonitor;
import com.djt.jukeanator_engine.domain.songlibrary.service.SongLibraryServiceImpl;
import com.djt.jukeanator_engine.domain.songlibrary.service.utils.CoverArtDownloader;
import com.djt.jukeanator_engine.domain.songlibrary.service.utils.DiscogsClientWrapper;
import com.djt.jukeanator_engine.domain.songlibrary.service.utils.JAudioTaggerClient;
import com.djt.jukeanator_engine.domain.songlibrary.service.utils.MusicBrainzClientWrapper;
import com.djt.jukeanator_engine.domain.songlibrary.service.utils.SongScanner;

/**
 * Tests of the Rip CD wizard's back end. Tagged {@code cd-rip} and so left out of the normal suite,
 * because one test needs the internet and one an audio CD in the drive. To run them: in Eclipse,
 * right-click this class, Run As, JUnit Test; or {@code ./mvnw test -Pcd-rip-tests}.
 *
 * <p>
 * The real-disc test is skipped when there is no audio CD. {@code -Dcdrip.drive=D:} (or
 * {@code /dev/sr0}) picks the drive; otherwise the first one found is used.
 */
@Tag("cd-rip")
class CdRipperTest {

  private static final String DRIVE = "TEST:";

  @TempDir
  Path tempDir;

  private Path music;
  private FakeCdDrives drives;
  private SongLibraryProperties properties;
  private MusicBrainzClientWrapper musicBrainz;
  private SongLibraryServiceImpl songLibraryService;
  private CdRipperService ripper;

  @BeforeEach
  void setUp() throws Exception {
    music = Files.createDirectory(tempDir.toRealPath().resolve("music"));
    drives = new FakeCdDrives();
    musicBrainz = mock(MusicBrainzClientWrapper.class);
  }

  // ── No disc or internet needed ──────────────────────────────────────────

  /** The worked example at https://musicbrainz.org/doc/Disc_ID_Calculation. */
  @Test
  void discId_matchesThePublishedExample() {

    int[] offsets = {150, 15363, 32314, 46592, 63414, 80489};
    DiscToc toc = toc(95462, offsets);

    assertThat(toc.discId()).isEqualTo("49HHV7Eb8UKF3aQiNmu1GR8vKTY-");
    assertThat(toc.musicBrainzToc()).isEqualTo("1+6+95462+150+15363+32314+46592+63414+80489");
  }

  @Test
  void enhancedCd_leavesOutTheDataSession() {

    DiscToc toc = DiscToc.of(List.of(new DiscToc.Entry(1, 0, true),
        new DiscToc.Entry(2, 10_000, true), new DiscToc.Entry(3, 31_400, false)), 50_000);

    assertThat(toc.audioTracks()).hasSize(2);
    assertThat(toc.leadOutSector()).isEqualTo(20_000);
    assertThat(toc.audioTracks().get(1).sectorCount()).isEqualTo(10_000);
  }

  @Test
  void songFileName_worksOnBothSystems_andReadsBack() {

    assertThat(LibraryNames.songFileName("AC/DC", 1, "What: \"Now\"?"))
        .isEqualTo("AC-DC - 01 - What- 'Now'.mp3");
    assertThat(LibraryNames.songFileName("Example Artist", 7, ""))
        .isEqualTo("Example Artist - 07 - Track 7.mp3");
    assertReadsBack("Blink-182", 3, "Song", "Blink 182");
    assertReadsBack("Example Artist", 12, "Song - Part 2", "Example Artist");
    assertReadsBack("50 Cent", 4, "99 Problems", "50 Cent");
    assertThat(LibraryNames.folderName("...Album.")).isEqualTo("Album");
    assertThat(LibraryNames.folderName("CON")).isEqualTo("_CON");
    assertThatThrownBy(() -> LibraryNames.folderName(" ?* "))
        .isInstanceOf(CdRipperException.class);
  }

  private static void assertReadsBack(String artist, int track, String song, String expected) {
    String fileName = LibraryNames.songFileName(artist, track, song);
    assertThat(SongFileEntity.extractArtistName(fileName)).isEqualTo(expected);
    assertThat(SongFileEntity.extractTrackNumber(fileName)).isEqualTo(track);
    assertThat(SongFileEntity.extractSongName(fileName)).isEqualTo(song);
  }

  @Test
  void multiDiscRelease_hasTheDiscNumberInItsFolderName() {
    assertThat(release(2, 3).albumFolderName()).isEqualTo("Example Album - Disc 2");
    assertThat(release(1, 1).albumFolderName()).isEqualTo("Example Album");
  }

  private static DiscReleaseDto release(int discNumber, int discCount) {
    return new DiscReleaseDto("id", "Example Artist", "Example Album", "1985", "Example Records",
        "US", "rock", "", discNumber, discCount, List.of(), true);
  }

  @Test
  void compilation_needsTwoDifferentArtists() {
    assertThat(LibraryNames.isCompilation(List.of("A", "a ", "A"))).isFalse();
    assertThat(LibraryNames.isCompilation(List.of("A", "Unknown", ""))).isFalse();
    assertThat(LibraryNames.isCompilation(List.of("A", "B"))).isTrue();
  }

  @Test
  void destination_withGenres() throws Exception {

    Files.createDirectories(music.resolve("Rock").resolve("The Band"));
    addExistingAlbum("Rock/The Band/First");
    addExistingAlbum("Soundtracks/A Film");
    startServices(true);

    assertThat(ripper.getGenreFolders()).contains("Rock", "Soundtracks");
    // Existing folders are reused whatever the upper and lower case.
    assertThat(ripper.resolveAlbumFolder(new AlbumLocationDto("rock", "the band", "Second")))
        .isEqualTo(music.resolve("Rock").resolve("The Band").resolve("Second").toString());
    assertThat(
        ripper.resolveAlbumFolder(new AlbumLocationDto("New/Genre", "Compilations", "Hits")))
            .isEqualTo(music.resolve("New").resolve("Genre").resolve("Compilations")
                .resolve("Hits").toString());
    // Soundtracks have no artist level.
    assertThat(ripper.resolveAlbumFolder(new AlbumLocationDto("Soundtracks", "Any", "New Film")))
        .isEqualTo(music.resolve("Soundtracks").resolve("New Film").toString());
    assertThatThrownBy(() -> ripper.resolveAlbumFolder(new AlbumLocationDto("", "A", "B")))
        .isInstanceOf(CdRipperException.class).hasMessageContaining("genre");
    // No name can lead out of the music folder.
    assertThatThrownBy(() -> ripper.resolveAlbumFolder(new AlbumLocationDto("..", "A", "B")))
        .isInstanceOf(CdRipperException.class);
  }

  @Test
  void ripAndAdd_addsOneAlbum_withoutGenres() throws Exception {

    addExistingAlbum("Old Artist/Old Album");
    startServices(false);

    AddRippedAlbumResult result = ripAndAdd("Example Artist", "Example Artist");

    Path album = music.resolve("Example Artist").resolve("Example Album");
    assertThat(result.albumFolder()).isEqualTo(album.toString());
    assertThat(result.inLibrary()).isTrue();
    assertThat(result.delta().albumsAdded()).isEqualTo(1);
    assertThat(result.delta().songsAdded()).isEqualTo(3);
    assertThat(result.delta().albumsRemoved()).isZero();
    assertThat(result.delta().songsRemoved()).isZero();

    assertThat(album.toFile().list()).containsExactlyInAnyOrder(
        "Example Artist - 01 - First Song.mp3", "Example Artist - 02 - Second Song.mp3",
        "Example Artist - 03 - Third Song.mp3", "cover.jpg", "metadata.txt");
    assertThat(Files.readAllLines(album.resolve("metadata.txt"), StandardCharsets.UTF_8))
        .contains("ReleaseDate=1985", "RecordLabel=Example Records", "HasExplicit=false");

    AudioFile song =
        AudioFileIO.read(album.resolve("Example Artist - 02 - Second Song.mp3").toFile());
    assertThat(song.getAudioHeader().getBitRateAsNumber()).isEqualTo(320);
    assertThat(song.getAudioHeader().isVariableBitRate()).isFalse();
    assertThat(((MP3AudioHeader) song.getAudioHeader()).getSampleRateAsNumber())
        .isEqualTo(44_100);
    assertThat(song.getAudioHeader().getTrackLength()).isBetween(1, 3);
    assertThat(song.getTag().getFirst(FieldKey.ARTIST)).isEqualTo("Example Artist");
    assertThat(song.getTag().getFirst(FieldKey.ALBUM)).isEqualTo("Example Album");
    assertThat(song.getTag().getFirst(FieldKey.TITLE)).isEqualTo("Second Song");
    assertThat(song.getTag().getFirst(FieldKey.TRACK)).isEqualTo("2");
    assertThat(song.getTag().getFirst(FieldKey.YEAR)).isEqualTo("1985");

    AlbumFolderEntity added = libraryAlbum("Example Album");
    assertThat(added.isCompilation()).isFalse();
    assertThat(added.getMetaData().getRecordLabel()).isEqualTo("Example Records");
    // Adding one CD does not look up the other, incomplete album again.
    verify(musicBrainz, never()).searchForAlbumMetadata(any(), any(),
        anyBoolean());
  }

  @Test
  void ripAndAdd_filesACompilationUnderItsGenre() throws Exception {

    addExistingAlbum("Rock/Old Artist/Old Album");
    startServices(true);

    AddRippedAlbumResult result = ripAndAdd("Compilations", "Guest Artist");

    assertThat(result.albumFolder()).isEqualTo(
        music.resolve("Rock").resolve("Compilations").resolve("Example Album").toString());
    assertThat(result.inLibrary()).isTrue();
    assertThat(result.delta().albumsAdded()).isEqualTo(1);
    assertThat(libraryAlbum("Example Album").isCompilation()).isTrue();
  }

  @Test
  void ripAndAdd_toAnIgnoredGenre_keepsItIgnored() throws Exception {

    addExistingAlbum("Pop/Old Artist/Old Album");
    addExistingAlbum("Rock/Old Artist/Old Album");
    Files.createFile(music.resolve("Rock").resolve("ignore.me"));
    startServices(true);

    assertThat(ripper.getGenreFolders()).containsExactly("Pop");
    assertThat(ripper.getIgnoredGenreFolders()).containsExactly("Rock");
    AddRippedAlbumResult result = ripAndAdd("Example Artist", "Example Artist");

    assertThat(result.ignored()).isTrue();
    assertThat(result.inLibrary()).isFalse();
    Path album = music.resolve("Rock").resolve("Example Artist").resolve("Example Album");
    assertThat(album.resolve("Example Artist - 01 - First Song.mp3")).exists();
    assertThat(music.resolve("Rock").resolve("ignore.me")).exists();

    songLibraryService.changeIgnoredGenres(List.of(), List.of("Rock"), new ScanProgressMonitor());
    assertThat(libraryAlbum("Example Album").getChildSongs()).hasSize(3);
  }

  @Test
  void ripAndAdd_createsANewGenre_orUsesItsEmptyFolder() throws Exception {

    addExistingAlbum("Pop/Old Artist/Old Album");
    startServices(true);
    assertThat(ripAndAdd("Example Artist", "Example Artist").inLibrary()).isTrue();
    assertThat(ripper.getGenreFolders()).containsExactly("Pop", "Rock");

    Files.createDirectory(music.resolve("Christmas Music"));
    assertThat(ripper.resolveAlbumFolder(
        new AlbumLocationDto("christmas music", "Compilations", "Carols"))).isEqualTo(
            music.resolve("Christmas Music").resolve("Compilations").resolve("Carols").toString());
  }

  @Test
  void add_neverTouchesAnExistingAlbumFolder() throws Exception {

    addExistingAlbum("Example Artist/Example Album");
    startServices(false);

    assertThatThrownBy(() -> ripAndAdd("Example Artist", "Example Artist"))
        .isInstanceOf(CdRipperException.class).hasMessageContaining("already exists");
    assertThat(music.resolve("Example Artist").resolve("Example Album").toFile().list())
        .containsExactly("Artist - 01 - Song.mp3");
  }

  @Test
  void add_leavesNothingBehind_whenATrackIsMissing() throws Exception {

    addExistingAlbum("Old Artist/Old Album");
    startServices(false);
    String workFolder = ripper.createWorkFolder();

    assertThatThrownBy(() -> ripper.addAlbumToLibrary(
        request(workFolder, "Example Artist", "Example Artist"), new ScanProgressMonitor()))
            .isInstanceOf(CdRipperException.class);
    assertThat(music.toFile().list()).containsExactly("Old Artist");
  }

  @Test
  void rip_readsBadSectorsAgain() throws Exception {

    startServices(false);
    drives.failuresLeft = 5;

    String workFolder = ripper.createWorkFolder();
    ripper.ripTrack(DRIVE, drives.toc, 1, workFolder, new RipMonitor(percent -> {
    }));

    assertThat(new File(workFolder).list()).containsExactly("track-01.mp3");
  }

  @Test
  void rip_failsRatherThanLeaveAGap() throws Exception {

    startServices(false);
    drives.failuresLeft = Integer.MAX_VALUE;

    String workFolder = ripper.createWorkFolder();
    assertThatThrownBy(
        () -> ripper.ripTrack(DRIVE, drives.toc, 1, workFolder, new RipMonitor(percent -> {
        }))).isInstanceOf(CdRipperException.class).hasMessageContaining("scratched");
    assertThat(new File(workFolder).list()).isEmpty();
  }

  @Test
  void rip_canBeCancelled_andRefusesAnotherDisc() throws Exception {

    startServices(false);
    String workFolder = ripper.createWorkFolder();

    RipMonitor monitor = new RipMonitor(percent -> {
    });
    monitor.requestCancel();
    assertThatThrownBy(() -> ripper.ripTrack(DRIVE, drives.toc, 1, workFolder, monitor))
        .isInstanceOf(CdRipCancelledException.class);
    assertThat(new File(workFolder).list()).isEmpty();

    DiscToc identified = drives.toc;
    drives.toc = toc(1_000, 150, 500);
    assertThatThrownBy(() -> ripper.ripTrack(DRIVE, identified, 1, workFolder, monitor))
        .isInstanceOf(CdRipperException.class).hasMessageContaining("has changed");
  }

  // ── Internet needed ─────────────────────────────────────────────────────

  /** The example lookup at https://musicbrainz.org/doc/MusicBrainz_API. */
  @Test
  void musicBrainz_findsReleasesByDiscLayout() {

    DiscToc toc = toc(267257, 150, 22767, 41887, 58317, 72102, 91375, 104652, 115380, 132165,
        143932, 159870, 174597);
    MusicBrainzClientWrapper client = new MusicBrainzClientWrapper();
    List<Integer> lengths = toc.audioTracks().stream().map(TocTrack::lengthSeconds).toList();

    List<DiscReleaseDto> byDisc = client.lookupByDisc(toc.discId(), toc.musicBrainzToc(), lengths);
    assertThat(byDisc).isNotEmpty().allSatisfy(release -> {
      assertThat(release.artistName()).isNotBlank();
      assertThat(release.albumName()).isNotBlank();
      assertThat(release.tracks()).isNotEmpty();
    });

    DiscReleaseDto first = byDisc.getFirst();
    List<DiscReleaseDto> byName =
        client.searchReleasesWithTracks(first.artistName(), first.albumName(), lengths, 2);
    assertThat(byName).isNotEmpty();
    assertThat(byName.getFirst().tracks()).hasSize(lengths.size());
  }

  // ── Audio CD needed ─────────────────────────────────────────────────────

  @Test
  void realDisc_ripsItsShortestTrack() throws Exception {

    CdDrives real = OperatingSystemDetector.getOperatingSystem() == OSType.WINDOWS
        ? new WindowsCdDrives() : new LinuxCdDrives();
    String drive = System.getProperty("cdrip.drive",
        real.listDrives().stream().findFirst().orElse(""));
    assumeTrue(!drive.isBlank(), "This computer has no CD drive");
    DiscToc toc;
    try {
      toc = real.readToc(drive);
    } catch (CdRipperException e) {
      assumeTrue(false, "No audio CD: " + e.getMessage());
      return;
    }
    assumeTrue(!toc.audioTracks().isEmpty(), "The disc in " + drive + " is not an audio CD");
    System.out.println("Disc ID " + toc.discId() + ", " + toc.audioTracks().size() + " tracks");

    TocTrack shortest = toc.audioTracks().stream()
        .min(Comparator.comparingInt(TocTrack::sectorCount)).orElseThrow();
    startServices(false, real);
    String workFolder = ripper.createWorkFolder();
    ripper.ripTrack(drive, toc, shortest.number(), workFolder, new RipMonitor(percent -> {
    }));

    File mp3 = Path.of(workFolder, String.format("track-%02d.mp3", shortest.number())).toFile();
    AudioFile audio = AudioFileIO.read(mp3);
    assertThat(audio.getAudioHeader().getBitRateAsNumber()).isEqualTo(320);
    assertThat(audio.getAudioHeader().getTrackLength()).isBetween(shortest.lengthSeconds() - 1,
        shortest.lengthSeconds() + 1);
  }

  // ── Fixtures ────────────────────────────────────────────────────────────

  private void startServices(boolean useGenre) throws Exception {
    startServices(useGenre, drives);
  }

  /** A real scanner and library service over the temporary music folder, already scanned once. */
  private void startServices(boolean useGenre, CdDrives cdDrives) throws Exception {

    properties = new SongLibraryProperties();
    properties.setUseGenre(useGenre);
    properties.setUseTopFolderForGenre(true);

    AppProperties appProperties = new AppProperties();
    appProperties.setDataDir(Files.createDirectories(tempDir.resolve("data")).toString());
    appProperties.setMode("standalone");

    LocationService locationService = mock(LocationService.class);
    when(locationService.getOrCreateOwnLocation(null))
        .thenReturn(new LocationEntity(1, "Test Location", null, null, "hash"));
    SongLibraryRepository repository =
        new SongLibraryRepositoryFileSystemImpl(appProperties.getDataDir());

    JAudioTaggerClient tagger = new JAudioTaggerClient();
    SongScanner scanner = new SongScanner(mock(DiscogsClientWrapper.class), musicBrainz, tagger,
        mock(CoverArtDownloader.class), false, false, useGenre, true, Set.of(".mp3"));
    songLibraryService = new SongLibraryServiceImpl(appProperties, repository, locationService,
        scanner, 100, mock(ApplicationEventPublisher.class));
    ripper = new CdRipperServiceImpl(appProperties.getDataDir(), cdDrives, songLibraryService,
        properties, musicBrainz, mock(CoverArtDownloader.class), tagger);

    ScanProgressMonitor monitor = new ScanProgressMonitor();
    monitor.setSkipInternetLookups(true);
    songLibraryService.scanFileSystemForSongs(new ScanRequest(music.toString()), monitor);
  }

  private void addExistingAlbum(String folder) throws IOException {
    Path album = Files.createDirectories(music.resolve(folder));
    Files.createFile(album.resolve("Artist - 01 - Song.mp3"));
  }

  private AddRippedAlbumResult ripAndAdd(String artistFolder, String thirdArtist)
      throws IOException {

    assertThat(ripper.readToc(DRIVE)).isEqualTo(drives.toc);
    String workFolder = ripper.createWorkFolder();
    List<Integer> percents = new ArrayList<>();
    for (TocTrack track : drives.toc.audioTracks()) {
      ripper.ripTrack(DRIVE, drives.toc, track.number(), workFolder,
          new RipMonitor(percents::add));
    }
    assertThat(percents).contains(100);
    ImageIO.write(new BufferedImage(500, 500, BufferedImage.TYPE_INT_RGB), "jpg",
        new File(ripper.coverArtPath(workFolder)));
    return ripper.addAlbumToLibrary(request(workFolder, artistFolder, thirdArtist),
        new ScanProgressMonitor());
  }

  private static AddRippedAlbumRequest request(String workFolder, String artistFolder,
      String thirdArtist) {
    return new AddRippedAlbumRequest(workFolder,
        new AlbumLocationDto("Rock", artistFolder, "Example Album"), "Example Album", "Rock",
        "1985", "Example Records", "", false,
        List.of(new RippedTrackDto(1, 1, "Example Artist", "First Song"),
            new RippedTrackDto(2, 2, "Example Artist", "Second Song"),
            new RippedTrackDto(3, 3, thirdArtist, "Third Song")));
  }

  private AlbumFolderEntity libraryAlbum(String name) {
    return songLibraryService.getSongLibraryRoot(songLibraryService.getOwnLocationId())
        .getAllAlbums().stream().filter(album -> name.equals(album.getName())).findFirst()
        .orElseThrow();
  }

  /** Offsets and lead-out as MusicBrainz writes them, 150 sectors past the drive's own. */
  private static DiscToc toc(int leadOut, int... offsets) {
    List<DiscToc.Entry> entries = new ArrayList<>();
    for (int offset : offsets) {
      entries.add(new DiscToc.Entry(entries.size() + 1, offset - 150, true));
    }
    return DiscToc.of(entries, leadOut - 150);
  }

  /** A disc of three two-second tones. */
  private static final class FakeCdDrives implements CdDrives {

    private DiscToc toc = CdRipperTest.toc(600, 150, 300, 450);
    private int failuresLeft;

    @Override
    public List<String> listDrives() {
      return List.of(DRIVE);
    }

    @Override
    public DiscToc readToc(String drive) {
      return toc;
    }

    @Override
    public void eject(String drive) {
      // Nothing to eject
    }

    @Override
    public SectorReader openReader(String drive) {
      return new SectorReader() {
        @Override
        public int maxSectorsPerRead() {
          return 20;
        }

        @Override
        public void read(int startSector, int count, byte[] buffer) throws IOException {
          if (startSector <= 40 && startSector + count > 40 && failuresLeft > 0) {
            failuresLeft--;
            throw new IOException("bad sector");
          }
          for (int i = 0; i < count * DiscToc.BYTES_PER_SECTOR; i += 4) {
            long sample = startSector * (DiscToc.BYTES_PER_SECTOR / 4L) + i / 4;
            short value = (short) (10_000 * Math.sin(2 * Math.PI * 440 * sample / 44_100));
            buffer[i] = buffer[i + 2] = (byte) value;
            buffer[i + 1] = buffer[i + 3] = (byte) (value >> 8);
          }
        }

        @Override
        public void close() {
          // Nothing to close
        }
      };
    }
  }
}
