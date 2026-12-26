package com.djt.jukeanator_engine.domain.cdripper.model;

/**
 * One track of an audio CD.
 *
 * @param number track number on the disc
 * @param startSector first sector, counted from the start of track 1 (without the 150-sector lead-in)
 * @param sectorCount number of audio sectors (75 per second)
 * @param audio false for a data track, which cannot be ripped
 */
public record TocTrack(int number, int startSector, int sectorCount, boolean audio) {

  public int lengthSeconds() {
    return Math.round(sectorCount / (float) DiscToc.SECTORS_PER_SECOND);
  }
}
