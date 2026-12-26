package com.djt.jukeanator_engine.domain.cdripper.dto;

import com.djt.jukeanator_engine.domain.songlibrary.service.ScanProgressMonitor.LibraryDelta;

/**
 * @param albumFolder full path of the new album folder
 * @param delta what the library scan added and removed; null if there was no scan
 * @param inLibrary false if the album is in an ignored genre, or the license's album or song limit
 *        kept it out
 * @param ignored whether the album is in an ignored genre, in which case there was no scan
 * @param licenseLimitNotice message about that limit, or null
 */
public record AddRippedAlbumResult(String albumFolder, LibraryDelta delta, boolean inLibrary,
    boolean ignored, String licenseLimitNotice) {
}
