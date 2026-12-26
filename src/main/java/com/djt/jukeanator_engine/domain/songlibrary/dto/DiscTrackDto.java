package com.djt.jukeanator_engine.domain.songlibrary.dto;

/** One track of a {@link DiscReleaseDto}. */
public record DiscTrackDto(int trackNumber, String artistName, String songName) {
}
