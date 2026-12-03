package com.djt.jukeanator_engine.domain.license.event;

/**
 * Published once per run when the license's song-play limit ({@code LicenseFeatures.maxPlaysPerRun})
 * has been reached. The jukebox UI tells the operator and exits; restarting resets the count.
 *
 * @param playsThisRun songs played since the application started
 * @param maxPlaysPerRun the license limit
 */
public record PlayLimitReachedEvent(int playsThisRun, int maxPlaysPerRun) {
}
