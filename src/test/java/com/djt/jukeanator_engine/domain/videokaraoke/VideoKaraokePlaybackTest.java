package com.djt.jukeanator_engine.domain.videokaraoke;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import com.djt.jukeanator_engine.domain.songlibrary.dto.SongDto;
import com.djt.jukeanator_engine.domain.songlibrary.model.MediaType;
import com.djt.jukeanator_engine.domain.songplayer.service.utils.Player;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class VideoKaraokePlaybackTest {

  @TempDir
  Path temp;
  private final Player player = mock(Player.class);
  private VideoKaraokePlayback playback;

  @BeforeEach
  void setUp() {
    playback = new VideoKaraokePlayback(mock(VideoKaraokeSupport.class),
        new KaraokeFileCache(temp.resolve("cache")));
  }

  private static SongDto song(MediaType type) {
    return new SongDto(1, "g", 1, "a", 1, "b", null, 1, "s", 1, 0, type);
  }

  @Test
  void aVideoIsPlayedAsItIs() {

    String path = temp.resolve("a.mp4").toString();
    when(player.playVideoMedia(any(), any(), any(), any())).thenReturn(true);

    assertTrue(playback.play(player, path, song(MediaType.VIDEO)));

    verify(player).playVideoMedia(path, path, null, null);
  }

  @Test
  void aLooseKaraokePairIsPlayedWithTheLyricsBesideIt() throws IOException {

    Path mp3 = Files.createFile(temp.resolve("a.mp3"));
    assertThrows(IOException.class,
        () -> playback.playableFiles(mp3.toString(), MediaType.KARAOKE));

    Path cdg = Files.createFile(temp.resolve("a.cdg"));
    VideoKaraokePlayback.PlayableFiles files =
        playback.playableFiles(mp3.toString(), MediaType.KARAOKE);
    assertEquals(mp3, files.media());
    assertEquals(cdg, files.lyrics());
  }

  @Test
  void aKaraokeVideoHasNoSeparateLyrics() throws IOException {
    assertNull(playback.playableFiles(temp.resolve("a.mp4").toString(), MediaType.KARAOKE)
        .lyrics());
  }

  @Test
  void aBadZipIsReportedAsNotPlayable_withoutTouchingThePlayerOrScreen() throws IOException {

    VideoScreen screen = mock(VideoScreen.class);
    playback.setVideoScreen(screen);
    Path zip = Files.write(temp.resolve("a.zip"), new byte[] {1, 2, 3});

    assertFalse(playback.play(player, zip.toString(), song(MediaType.KARAOKE)));

    verify(screen, never()).prepare(any());
    verify(player, never()).playVideoMedia(eq(zip.toString()), any(), any(), any());
  }
}
