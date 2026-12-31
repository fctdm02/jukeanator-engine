package com.djt.jukeanator_engine.domain.songqueue.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import com.djt.jukeanator_engine.domain.common.model.utils.ObjectMappers;
import com.djt.jukeanator_engine.domain.songlibrary.dto.GenreDto;
import com.djt.jukeanator_engine.domain.songlibrary.dto.SongDto;
import com.djt.jukeanator_engine.domain.songlibrary.model.MediaType;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;

class SingerNameTest {

  private final ObjectMapper mapper = ObjectMappers.create();

  @Test
  void cleansTheName() {
    assertEquals("Tom M", AddSongToQueueRequest.cleanSingerName("  Tom \n\t M\u0000 "));
    assertNull(AddSongToQueueRequest.cleanSingerName(" \n "));
    assertNull(AddSongToQueueRequest.cleanSingerName(null));
    assertEquals(40, AddSongToQueueRequest.cleanSingerName("x".repeat(500)).length());
    assertEquals(39, AddSongToQueueRequest
        .cleanSingerName("x".repeat(39) + "\uD83C\uDFA4").length(), "no half characters");
  }

  @Test
  void aSongIsTitledWithItsSinger() {
    assertEquals("Crazy", new SongQueueEntryDto("LOCAL", song(MediaType.KARAOKE), 1, "a")
        .titleWithSinger());
    assertEquals("Tom - Crazy",
        new SongQueueEntryDto("LOCAL", song(MediaType.KARAOKE), 1, "a", "Tom").titleWithSinger());
  }

  /** An older master or jukebox rejects messages with fields it does not know. */
  @Test
  void messagesAboutMusicHaveNoNewFields() throws Exception {
    String request = mapper.writeValueAsString(new AddSongToQueueRequest("LOCAL", 3, 4, 1, false));
    String entry =
        mapper.writeValueAsString(new SongQueueEntryDto("LOCAL", song(MediaType.AUDIO), 1, "a"));
    String saved = mapper.writeValueAsString(
        new SongQueueEntryPersistenceDto("LOCAL", 3, 4, "a", 1, null, null));
    String genre = mapper.writeValueAsString(new GenreDto(1, "Rock", List.of(3), 0));
    for (String json : List.of(request, entry, saved, genre)) {
      assertFalse(json.contains("singerName") || json.contains("mediaType"), json);
    }
    assertEquals(MediaType.AUDIO,
        mapper.readValue(entry, SongQueueEntryDto.class).song().mediaType());
    assertNull(mapper.readValue(request, AddSongToQueueRequest.class).singerName());
  }

  @Test
  void karaokeKeepsItsTypeAndSinger() throws Exception {
    String json = mapper.writeValueAsString(
        new SongQueueEntryDto("LOCAL", song(MediaType.KARAOKE), 1, "a", "Tom"));
    assertTrue(json.contains("KARAOKE"), json);
    SongQueueEntryDto read = mapper.readValue(json, SongQueueEntryDto.class);
    assertEquals("Tom", read.singerName());
    assertEquals(MediaType.KARAOKE, read.song().mediaType());
  }

  private static SongDto song(MediaType type) {
    return new SongDto(1, "Karaoke", 2, "Patsy Cline", 3, "SC2002", null, 4, "Crazy", 4, 0, type);
  }
}
