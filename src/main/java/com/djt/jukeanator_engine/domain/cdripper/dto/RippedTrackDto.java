package com.djt.jukeanator_engine.domain.cdripper.dto;

/**
 * A ripped track with the names the operator settled on.
 *
 * @param discTrackNumber track number on the CD, which names the ripped file in the work folder
 * @param trackNumber track number to use in the library
 */
public record RippedTrackDto(int discTrackNumber, int trackNumber, String artistName,
    String songName) {
}
