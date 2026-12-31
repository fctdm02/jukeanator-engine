package com.djt.jukeanator_engine.domain.videokaraoke;

/**
 * What a video or karaoke file name says about the song.
 *
 * @param trackNumber the track on its disc, or null if the name has none
 * @param artistName never blank; {@code "Unknown"} if the name has none
 * @param title never blank
 */
public record ParsedMediaName(Integer trackNumber, String artistName, String title) {
}
