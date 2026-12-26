package com.djt.jukeanator_engine.domain.cdripper.dto;

/**
 * Where a ripped album goes in the library.
 *
 * @param genreFolder genre folder relative to the music folder (e.g. {@code Rock} or
 *        {@code Billboard/60s}); ignored when genres are not in use
 * @param artistFolder artist folder name, or {@code Compilations}
 * @param albumFolder album folder name
 */
public record AlbumLocationDto(String genreFolder, String artistFolder, String albumFolder) {
}
