package com.djt.jukeanator_engine.domain.cdripper.drive;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import com.djt.jukeanator_engine.domain.cdripper.exception.CdRipperException;
import com.djt.jukeanator_engine.domain.cdripper.model.DiscToc;
import com.sun.jna.LastErrorException;
import com.sun.jna.Library;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.NativeLong;

/** Reads audio CDs on Linux through the kernel's CD-ROM ioctls (see linux/cdrom.h). */
public class LinuxCdDrives implements CdDrives {

  /** The C library functions used; ioctl is variadic, as in C. */
  interface CLibrary extends Library {
    int open(String path, int flags) throws LastErrorException;

    int close(int fd) throws LastErrorException;

    int ioctl(int fd, NativeLong request, Object... args) throws LastErrorException;
  }

  private static final Path DRIVE_INFO = Path.of("/proc/sys/dev/cdrom/info");
  private static final String DRIVE_NAME_PREFIX = "drive name:";

  private static final int O_RDONLY = 0;
  /** Lets the device open with no disc, or an audio disc, in the drive. */
  private static final int O_NONBLOCK = 0x800;

  private static final int CDROMREADTOCHDR = 0x5305;
  private static final int CDROMREADTOCENTRY = 0x5306;
  private static final int CDROMEJECT = 0x5309;
  private static final int CDROMREADAUDIO = 0x530E;
  private static final int CDROM_DRIVE_STATUS = 0x5326;
  private static final int CDROM_LOCKDOOR = 0x5329;

  private static final int CDSL_CURRENT = Integer.MAX_VALUE;
  private static final int CDS_NO_DISC = 1;
  private static final int CDS_TRAY_OPEN = 2;
  private static final int CDS_DRIVE_NOT_READY = 3;

  private static final byte CDROM_LBA = 1;
  private static final int LEAD_OUT_TRACK = 0xAA;
  private static final int DATA_TRACK_FLAG = 0x04;
  /** The kernel rejects larger reads. */
  private static final int MAX_SECTORS_PER_READ = 75;

  private static final int ENOENT = 2;
  private static final int EACCES = 13;
  private static final int ENOMEDIUM = 123;

  private final CLibrary c = Native.load("c", CLibrary.class);

  @Override
  public List<String> listDrives() {

    List<String> drives = new ArrayList<>();
    try {
      for (String line : Files.readAllLines(DRIVE_INFO)) {
        if (line.startsWith(DRIVE_NAME_PREFIX)) {
          for (String name : line.substring(DRIVE_NAME_PREFIX.length()).strip().split("\\s+")) {
            if (!name.isBlank()) {
              drives.add("/dev/" + name);
            }
          }
        }
      }
    } catch (IOException e) {
      // The file does not exist when the computer has no CD drive.
      return List.of();
    }
    drives.sort(Comparator.naturalOrder());
    return drives;
  }

  @Override
  public DiscToc readToc(String drive) {

    int fd = open(drive);
    try (Memory header = new Memory(2); Memory entry = new Memory(12)) {
      requireDisc(fd, drive);
      ioctl(fd, CDROMREADTOCHDR, header);
      int first = header.getByte(0) & 0xFF;
      int last = header.getByte(1) & 0xFF;
      List<DiscToc.Entry> entries = new ArrayList<>();
      for (int number = first; number <= last; number++) {
        readEntry(fd, entry, number);
        int control = (entry.getByte(1) >> 4) & 0x0F;
        entries.add(
            new DiscToc.Entry(number, entry.getInt(4), (control & DATA_TRACK_FLAG) == 0));
      }
      readEntry(fd, entry, LEAD_OUT_TRACK);
      return DiscToc.of(entries, entry.getInt(4));
    } catch (LastErrorException e) {
      throw failure(drive, e);
    } finally {
      closeQuietly(fd);
    }
  }

  @Override
  public SectorReader openReader(String drive) {
    return new LinuxSectorReader(open(drive));
  }

  @Override
  public void eject(String drive) {

    int fd = open(drive);
    try {
      ioctl(fd, CDROM_LOCKDOOR, 0);
      ioctl(fd, CDROMEJECT, 0);
    } catch (LastErrorException e) {
      throw new CdRipperException("Linux could not eject the disc in " + drive + " (error "
          + e.getErrorCode() + ").", e);
    } finally {
      closeQuietly(fd);
    }
  }

  /** struct cdrom_tocentry: track, adr/ctrl, format, (pad), address, data mode. */
  private void readEntry(int fd, Memory entry, int track) {
    entry.clear();
    entry.setByte(0, (byte) track);
    entry.setByte(2, CDROM_LBA);
    ioctl(fd, CDROMREADTOCENTRY, entry);
  }

  private void requireDisc(int fd, String drive) {

    int status = ioctl(fd, CDROM_DRIVE_STATUS, CDSL_CURRENT);
    if (status == CDS_NO_DISC || status == CDS_TRAY_OPEN) {
      throw new CdRipperException("There is no disc in " + drive + ".");
    }
    if (status == CDS_DRIVE_NOT_READY) {
      throw new CdRipperException(
          "The CD drive is still starting. Wait a few seconds and press Refresh.");
    }
  }

  private int ioctl(int fd, int request, Object argument) {
    return c.ioctl(fd, new NativeLong(request), argument);
  }

  private int open(String drive) {

    String device = drive == null ? "" : drive.strip();
    if (!device.startsWith("/dev/")) {
      throw new CdRipperException("Enter the CD drive as a device, for example /dev/sr0. An audio "
          + "CD has no files, so a mount folder cannot be used.");
    }
    try {
      return c.open(device, O_RDONLY | O_NONBLOCK);
    } catch (LastErrorException e) {
      throw failure(drive, e);
    }
  }

  private void closeQuietly(int fd) {
    try {
      c.close(fd);
    } catch (LastErrorException e) {
      // Nothing useful can be done about a failed close of a read-only device.
    }
  }

  private static CdRipperException failure(String drive, LastErrorException e) {
    return new CdRipperException(switch (e.getErrorCode()) {
      case ENOENT -> "There is no CD drive at " + drive + ".";
      case EACCES -> "This user may not read " + drive + ". Run: sudo usermod -aG cdrom $USER, "
          + "then log out and back in.";
      case ENOMEDIUM -> "There is no disc in " + drive + ".";
      default -> "The CD drive " + drive + " could not be read (Linux error " + e.getErrorCode()
          + ").";
    }, e);
  }

  private final class LinuxSectorReader implements SectorReader {

    /** struct cdrom_read_audio: the buffer pointer is aligned to the pointer size. */
    private static final int BUFFER_POINTER_OFFSET = 12;

    private final int fd;
    private final Memory request = new Memory(24);
    private final Memory data =
        new Memory((long) MAX_SECTORS_PER_READ * DiscToc.BYTES_PER_SECTOR);

    LinuxSectorReader(int fd) {
      this.fd = fd;
    }

    @Override
    public int maxSectorsPerRead() {
      return MAX_SECTORS_PER_READ;
    }

    @Override
    public void read(int startSector, int count, byte[] buffer) throws IOException {

      request.clear();
      request.setInt(0, startSector);
      request.setByte(4, CDROM_LBA);
      request.setInt(8, count);
      request.setPointer(Native.POINTER_SIZE == 8 ? 16 : BUFFER_POINTER_OFFSET, data);
      try {
        ioctl(fd, CDROMREADAUDIO, request);
      } catch (LastErrorException e) {
        throw new IOException("Linux error " + e.getErrorCode() + " at sector " + startSector, e);
      }
      data.read(0, buffer, 0, count * DiscToc.BYTES_PER_SECTOR);
    }

    @Override
    public void close() {
      closeQuietly(fd);
      request.close();
      data.close();
    }
  }
}
