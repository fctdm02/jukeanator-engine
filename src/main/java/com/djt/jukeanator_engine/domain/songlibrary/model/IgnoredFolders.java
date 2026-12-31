package com.djt.jukeanator_engine.domain.songlibrary.model;

import java.io.File;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The folders below a music folder that library scans skip because they hold a file named
 * {@value #MARKER_FILENAME}. What was found is remembered, so use a new instance after a change.
 */
public final class IgnoredFolders {

  public static final String MARKER_FILENAME = "ignore.me";

  private final Path root;
  private final Map<Path, Boolean> ignoredByFolder = new HashMap<>();

  public IgnoredFolders(String rootPath) {
    this.root = Path.of(rootPath);
  }

  public static boolean hasMarker(File folder) {
    return new File(folder, MARKER_FILENAME).isFile();
  }

  /** Whether the file is in an ignored folder, at any level below (or at) the music folder. */
  public boolean contains(String filePath) {
    try {
      return isIgnored(Path.of(filePath).getParent());
    } catch (InvalidPathException e) {
      return false; // e.g. a play count carried over from another operating system
    }
  }

  private boolean isIgnored(Path folder) {

    if (folder == null || !folder.startsWith(root)) {
      return false;
    }
    Boolean known = ignoredByFolder.get(folder);
    if (known == null) {
      known = hasMarker(folder.toFile()) || isIgnored(folder.getParent());
      ignoredByFolder.put(folder, known);
    }
    return known;
  }

  /**
   * The ignored folders that are genres, relative to the music folder and with {@code /} between
   * levels. Every ignored folder directly in the music folder counts. When genres can be nested, so
   * do deeper ones that hold albums at least two levels down, which an ignored artist or album does
   * not.
   */
  public List<String> genreFolders(boolean nested, Set<String> songFileExtensions) {

    List<String> found = new ArrayList<>();
    for (File folder : subfolders(root.toFile())) {
      if (hasMarker(folder)) {
        found.add(relative(folder));
      } else if (nested && !MediaType.forTopFolder(folder.getName()).hasPicture()) {
        findNested(folder, songFileExtensions, found);
      }
    }
    found.sort(String.CASE_INSENSITIVE_ORDER);
    return found;
  }

  private void findNested(File parent, Set<String> songFileExtensions, List<String> found) {

    for (File folder : subfolders(parent)) {
      if (!hasMarker(folder)) {
        findNested(folder, songFileExtensions, found);
      } else if (subfolders(folder).stream().flatMap(artist -> subfolders(artist).stream())
          .anyMatch(album -> hasSongs(album, songFileExtensions))) {
        found.add(relative(folder));
      }
    }
  }

  private String relative(File folder) {
    return root.relativize(folder.toPath()).toString().replace(File.separatorChar, '/');
  }

  private static List<File> subfolders(File folder) {
    File[] children = folder.listFiles(child -> child.isDirectory() && !child.isHidden());
    return children == null ? List.of() : List.of(children);
  }

  private static boolean hasSongs(File folder, Set<String> songFileExtensions) {
    String[] songs = folder.list((dir, name) -> name.lastIndexOf('.') > 0 && songFileExtensions
        .contains(name.substring(name.lastIndexOf('.')).toLowerCase(Locale.ROOT)));
    return songs != null && songs.length > 0;
  }
}
