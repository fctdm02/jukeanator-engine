package com.djt.jukeanator_engine.domain.cdripper.drive;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import com.djt.jukeanator_engine.domain.cdripper.exception.CdRipperException;
import com.djt.jukeanator_engine.domain.cdripper.model.DiscToc;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.WinBase;
import com.sun.jna.platform.win32.WinNT;
import com.sun.jna.platform.win32.WinNT.HANDLE;
import com.sun.jna.ptr.IntByReference;

/** Reads audio CDs on Windows through the CD-ROM driver's device control codes. */
public class WindowsCdDrives implements CdDrives {

  private static final int IOCTL_CDROM_READ_TOC = 0x00024000;
  private static final int IOCTL_CDROM_RAW_READ = 0x0002403E;
  private static final int IOCTL_STORAGE_EJECT_MEDIA = 0x002D4808;

  private static final int TOC_SIZE = 804;
  private static final int TOC_HEADER_SIZE = 4;
  private static final int TOC_ENTRY_SIZE = 8;
  private static final int LEAD_OUT_TRACK = 0xAA;
  private static final int DATA_TRACK_FLAG = 0x04;
  private static final int LEAD_IN_SECTORS = 150;

  /** RAW_READ_INFO offsets are in 2048-byte units, whatever the real sector size. */
  private static final long RAW_READ_OFFSET_UNIT = 2048L;
  private static final int TRACK_MODE_CDDA = 2;
  /** Keeps one read under the 64 KB many drives and USB adapters accept. */
  private static final int MAX_SECTORS_PER_READ = 20;

  private static final int ERROR_ACCESS_DENIED = 5;
  private static final int ERROR_NOT_READY = 21;
  private static final int ERROR_NO_MEDIA_IN_DRIVE = 1112;
  private static final int ERROR_UNRECOGNIZED_MEDIA = 1785;

  private final Kernel32 kernel32 = Kernel32.INSTANCE;

  @Override
  public List<String> listDrives() {

    List<String> drives = new ArrayList<>();
    for (char c = 'A'; c <= 'Z'; c++) {
      String letter = c + ":";
      if (kernel32.GetDriveType(letter + "\\") == WinBase.DRIVE_CDROM) {
        drives.add(letter);
      }
    }
    return drives;
  }

  @Override
  public DiscToc readToc(String drive) {

    HANDLE handle = open(drive);
    try (Memory toc = new Memory(TOC_SIZE)) {
      toc.clear();
      IntByReference returned = new IntByReference();
      if (!kernel32.DeviceIoControl(handle, IOCTL_CDROM_READ_TOC, null, 0, toc, TOC_SIZE, returned,
          null)) {
        throw failure(drive, Native.getLastError());
      }

      List<DiscToc.Entry> entries = new ArrayList<>();
      int leadOut = 0;
      int count = (returned.getValue() - TOC_HEADER_SIZE) / TOC_ENTRY_SIZE;
      for (int i = 0; i < count; i++) {
        long at = TOC_HEADER_SIZE + (long) i * TOC_ENTRY_SIZE;
        int control = toc.getByte(at + 1);
        int number = toc.getByte(at + 2) & 0xFF;
        int minutes = toc.getByte(at + 5) & 0xFF;
        int seconds = toc.getByte(at + 6) & 0xFF;
        int frames = toc.getByte(at + 7) & 0xFF;
        int sector =
            (minutes * 60 + seconds) * DiscToc.SECTORS_PER_SECOND + frames - LEAD_IN_SECTORS;
        if (number == LEAD_OUT_TRACK) {
          leadOut = sector;
          break;
        }
        entries.add(new DiscToc.Entry(number, sector, (control & DATA_TRACK_FLAG) == 0));
      }
      return DiscToc.of(entries, leadOut);
    } finally {
      kernel32.CloseHandle(handle);
    }
  }

  @Override
  public SectorReader openReader(String drive) {
    return new WindowsSectorReader(open(drive));
  }

  @Override
  public void eject(String drive) {

    HANDLE handle = open(drive);
    try {
      if (!kernel32.DeviceIoControl(handle, IOCTL_STORAGE_EJECT_MEDIA, null, 0, null, 0,
          new IntByReference(), null)) {
        throw new CdRipperException("Windows could not eject the disc in " + drive + " (error "
            + Native.getLastError() + ").");
      }
    } finally {
      kernel32.CloseHandle(handle);
    }
  }

  private HANDLE open(String drive) {

    String letter = drive == null ? "" : drive.strip().replaceAll("[\\\\/]+$", "");
    if (!letter.matches("[A-Za-z]:?")) {
      throw new CdRipperException("Enter the CD drive as a drive letter, for example D:");
    }
    String device = "\\\\.\\" + letter.charAt(0) + ":";
    HANDLE handle = kernel32.CreateFile(device, WinNT.GENERIC_READ,
        WinNT.FILE_SHARE_READ | WinNT.FILE_SHARE_WRITE, null, WinNT.OPEN_EXISTING, 0, null);
    if (handle == null || WinBase.INVALID_HANDLE_VALUE.equals(handle)) {
      throw failure(drive, Native.getLastError());
    }
    return handle;
  }

  private static CdRipperException failure(String drive, int error) {
    return new CdRipperException(switch (error) {
      case ERROR_NOT_READY, ERROR_NO_MEDIA_IN_DRIVE -> "There is no disc in " + drive
          + ", or the drive is still starting. Wait a few seconds and press Refresh.";
      case ERROR_UNRECOGNIZED_MEDIA -> "The disc in " + drive + " could not be read.";
      case ERROR_ACCESS_DENIED -> "Windows did not allow access to " + drive
          + ". Close any other program that is using the CD drive.";
      default -> "The CD drive " + drive + " could not be read (Windows error " + error + ").";
    });
  }

  private final class WindowsSectorReader implements SectorReader {

    private final HANDLE handle;
    private final Memory request = new Memory(16);
    private final Memory data =
        new Memory((long) MAX_SECTORS_PER_READ * DiscToc.BYTES_PER_SECTOR);

    WindowsSectorReader(HANDLE handle) {
      this.handle = handle;
    }

    @Override
    public int maxSectorsPerRead() {
      return MAX_SECTORS_PER_READ;
    }

    @Override
    public void read(int startSector, int count, byte[] buffer) throws IOException {

      int bytes = count * DiscToc.BYTES_PER_SECTOR;
      request.setLong(0, startSector * RAW_READ_OFFSET_UNIT);
      request.setInt(8, count);
      request.setInt(12, TRACK_MODE_CDDA);
      IntByReference returned = new IntByReference();
      Pointer target = data;
      if (!kernel32.DeviceIoControl(handle, IOCTL_CDROM_RAW_READ, request, 16, target, bytes,
          returned, null)) {
        throw new IOException("Windows error " + Native.getLastError() + " at sector "
            + startSector);
      }
      if (returned.getValue() != bytes) {
        throw new IOException("Short read at sector " + startSector);
      }
      data.read(0, buffer, 0, bytes);
    }

    @Override
    public void close() {
      kernel32.CloseHandle(handle);
      request.close();
      data.close();
    }
  }
}
