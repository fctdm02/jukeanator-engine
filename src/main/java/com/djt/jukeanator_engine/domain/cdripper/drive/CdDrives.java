package com.djt.jukeanator_engine.domain.cdripper.drive;

import java.io.Closeable;
import java.io.IOException;
import java.util.List;
import com.djt.jukeanator_engine.domain.cdripper.model.DiscToc;

/** Access to the CD drives of this computer. One implementation per operating system. */
public interface CdDrives {

  /** Drive names as the operator knows them, e.g. {@code D:} or {@code /dev/sr0}. */
  List<String> listDrives();

  /**
   * @throws com.djt.jukeanator_engine.domain.cdripper.exception.CdRipperException with a message for
   *         the operator if there is no disc, no audio, or no access to the drive
   */
  DiscToc readToc(String drive);

  /** Opens the drive for reading audio; the caller closes the reader. */
  SectorReader openReader(String drive);

  void eject(String drive);

  interface SectorReader extends Closeable {

    int maxSectorsPerRead();

    /** Reads {@code count} audio sectors (16-bit little-endian stereo) into {@code buffer}. */
    void read(int startSector, int count, byte[] buffer) throws IOException;
  }
}
