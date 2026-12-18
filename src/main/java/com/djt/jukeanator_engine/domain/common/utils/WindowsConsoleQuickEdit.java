package com.djt.jukeanator_engine.domain.common.utils;

import com.djt.jukeanator_engine.domain.common.utils.OperatingSystemDetector.OSType;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.WinBase;
import com.sun.jna.platform.win32.WinNT.HANDLE;
import com.sun.jna.ptr.IntByReference;

/**
 * Turns off QuickEdit mode on the Windows console window the application was started in (e.g. by
 * the kiosk's {@code GO.CMD}).
 *
 * <p>
 * With QuickEdit on, a single click inside the console window puts it in "Select" mode, and
 * Windows then blocks every write to the console until the selection is cleared. Console logging
 * is asynchronous (see {@code logback-spring.xml}), so this no longer freezes the application, but
 * console output would still stop; turning QuickEdit off keeps it flowing.
 */
public final class WindowsConsoleQuickEdit {

  private static final int ENABLE_QUICK_EDIT_MODE = 0x0040;
  private static final int ENABLE_EXTENDED_FLAGS = 0x0080;

  private WindowsConsoleQuickEdit() {}

  /**
   * Disables QuickEdit mode on the attached console, if any. Never throws.
   *
   * @return a one-line description of the outcome, for logging once logging is configured
   */
  public static String disable() {

    if (OperatingSystemDetector.getOperatingSystem() != OSType.WINDOWS) {
      return "Console QuickEdit: not Windows, nothing to do";
    }
    try {
      Kernel32 kernel32 = Kernel32.INSTANCE;
      HANDLE input = kernel32.GetStdHandle(Kernel32.STD_INPUT_HANDLE);
      if (input == null || WinBase.INVALID_HANDLE_VALUE.equals(input)) {
        return "Console QuickEdit: no console input handle, nothing to do";
      }
      IntByReference mode = new IntByReference();
      if (!kernel32.GetConsoleMode(input, mode)) {
        // No console attached (e.g. started with javaw or with stdin redirected).
        return "Console QuickEdit: no console attached, nothing to do";
      }
      int current = mode.getValue();
      if ((current & ENABLE_QUICK_EDIT_MODE) == 0) {
        return "Console QuickEdit: already off";
      }
      int updated = (current & ~ENABLE_QUICK_EDIT_MODE) | ENABLE_EXTENDED_FLAGS;
      if (!kernel32.SetConsoleMode(input, updated)) {
        return "Console QuickEdit: could not be turned off (error " + kernel32.GetLastError() + ")";
      }
      return "Console QuickEdit: turned off, so a click in the console window cannot pause output";
    } catch (Throwable t) {
      return "Console QuickEdit: could not be turned off (" + t + ")";
    }
  }
}
