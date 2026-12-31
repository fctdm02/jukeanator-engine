package com.djt.jukeanator_engine.domain.videokaraoke;

import com.djt.jukeanator_engine.domain.common.utils.OperatingSystemDetector;
import com.djt.jukeanator_engine.domain.common.utils.OperatingSystemDetector.OSType;
import com.sun.jna.NativeLibrary;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.WinDef.DWORD;
import com.sun.jna.platform.win32.WinNT;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Converts a video with a separate VLC process, so that neither a crash nor its use of the
 * processor can disturb the jukebox's own playback.
 */
class VlcConverter {

  private static final Logger log = LoggerFactory.getLogger(VlcConverter.class);

  private static final String AAC = "acodec=mp4a,ab=192,channels=2,samplerate=44100";
  /** Two threads leave the rest of the processor to the jukebox. */
  private static final String H264 =
      "vcodec=h264,venc=x264{preset=veryfast,profile=main,threads=2},";
  private static final long TIMEOUT_MINUTES = 15;
  private static final int PROCESS_SET_INFORMATION = 0x0200;
  private static final int BELOW_NORMAL_PRIORITY_CLASS = 0x4000;

  private volatile Process process;

  /** @return whether {@code target} was written; a stopped conversion leaves an unusable file */
  boolean convert(Path source, Path target, boolean convertPicture)
      throws IOException, InterruptedException {

    String destination = target.toAbsolutePath().toString().replace('\\', '/')
        .replace("'", "\\'");
    List<String> command = new ArrayList<>();
    if (OperatingSystemDetector.getOperatingSystem() == OSType.LINUX) {
      command.addAll(List.of("nice", "-n", "15"));
    }
    command.addAll(List.of(vlcProgram(), "-I", "dummy", "--ignore-config", "--no-one-instance"));
    if (OperatingSystemDetector.getOperatingSystem() == OSType.WINDOWS) {
      command.add("--dummy-quiet");
    }
    command.addAll(List.of(source.toAbsolutePath().toString(),
        "--sout", "#transcode{" + (convertPicture ? H264 : "") + AAC
            + "}:std{access=file,mux=mp4{faststart},dst='" + destination + "'}",
        "vlc://quit"));

    Process started = new ProcessBuilder(command).redirectErrorStream(true)
        .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
    process = started;
    lowerPriority(started);
    try {
      if (!started.waitFor(TIMEOUT_MINUTES, TimeUnit.MINUTES)) {
        log.warn("Stopping the conversion of {}: it takes too long", source);
        return false;
      }
      return Files.isRegularFile(target) && Files.size(target) > 0;
    } finally {
      process = null;
      if (started.isAlive()) {
        started.destroyForcibly().waitFor(5, TimeUnit.SECONDS);
      }
    }
  }

  /** Stops the running conversion, if any. */
  void stop() {
    Process running = process;
    if (running != null) {
      running.destroyForcibly();
    }
  }

  /** The program that belongs to the VLC library the jukebox plays with. */
  private static String vlcProgram() {

    if (OperatingSystemDetector.getOperatingSystem() != OSType.WINDOWS) {
      return "vlc";
    }
    Path folder = NativeLibrary.getInstance("libvlc").getFile().toPath().getParent();
    return folder.resolve("vlc.exe").toString();
  }

  private static void lowerPriority(Process started) {

    if (OperatingSystemDetector.getOperatingSystem() != OSType.WINDOWS) {
      return;
    }
    WinNT.HANDLE handle =
        Kernel32.INSTANCE.OpenProcess(PROCESS_SET_INFORMATION, false, (int) started.pid());
    if (handle != null) {
      Kernel32.INSTANCE.SetPriorityClass(handle, new DWORD(BELOW_NORMAL_PRIORITY_CLASS));
      Kernel32.INSTANCE.CloseHandle(handle);
    }
  }
}
