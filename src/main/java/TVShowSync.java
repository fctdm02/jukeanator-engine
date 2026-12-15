import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * One-off mirror utility for the TV Shows library.
 *
 * Same intent as MovieSync (one-way strict mirror of A onto B, A is never
 * deleted from), but TV Shows is a nested tree - Show/Season/episode files,
 * sometimes an extra level ("Movies" subfolders, multi-part specials) -
 * rather than one flat folder. So reconciliation recurses directory by
 * directory, mirroring A's structure onto B and matching/deleting files
 * within each corresponding directory, instead of one global flat index.
 *
 * Pass 0 deletes macOS AppleDouble cruft ("._*" files and ".DS_Store") from
 * both A and B, anywhere in the tree.
 *
 * Pass 1 sanitizes names in place on both A and B wherever a file or
 * directory name contains a character reserved on Windows-style
 * (exFAT/NTFS) filesystems (" ? : * &lt; &gt; |), or has a trailing dot/space
 * (also silently illegal on those filesystems - this is what made
 * "...war." on A and "...war" on B look like two different shows). Renames
 * happen deepest-first so a directory rename never invalidates an
 * already-collected child path.
 *
 * Pass 2/3 recursively reconciles each directory level:
 * - Only on A -&gt; copy to B (new episode/show).
 * - Only on B -&gt; delete from B (orphan file, or orphan subdirectory deleted
 *   recursively - no match on A at all).
 * - On both, same extension -&gt; if A's file has a strictly newer
 *   last-modified time than B's, delete B's old file and copy A's over;
 *   otherwise leave as-is.
 * - On both, different extension(s) -&gt; A always wins: delete all of B's
 *   variant(s) for that base name and copy A's file over.
 *
 * SAFETY: this program deletes files (and orphan subdirectories, recursively)
 * on B - that's the point, a strict mirror of A - but it never deletes
 * anything on A. Every delete and copy is logged individually before it
 * happens, and wrapped in its own try/catch so a single failure does not
 * abort the run.
 */
public class TVShowSync {

    private static final Path NAS_TV_SHOWS = Paths.get("/mnt/readynas-media/TV Shows");          // A
    private static final Path BACKUP_TV_SHOWS = Paths.get("/media/lmuser/Expansion/TV Shows");    // B

    public static void main(String[] args) throws IOException {
        if (!Files.isDirectory(NAS_TV_SHOWS)) {
            System.err.println("Invalid directory: " + NAS_TV_SHOWS);
            return;
        }
        if (!Files.isDirectory(BACKUP_TV_SHOWS)) {
            System.err.println("Invalid directory: " + BACKUP_TV_SHOWS);
            return;
        }

        System.out.println("=== Pass 0: deleting macOS cruft files ===");
        System.out.println();
        System.out.println("-- NAS (A): " + NAS_TV_SHOWS + " --");
        List<String> cruftA = deleteCruft(NAS_TV_SHOWS);
        System.out.println();
        System.out.println("-- Backup (B): " + BACKUP_TV_SHOWS + " --");
        List<String> cruftB = deleteCruft(BACKUP_TV_SHOWS);

        System.out.println();
        System.out.println("=== Pass 1: sanitizing names for exFAT/NTFS compatibility ===");
        System.out.println();
        System.out.println("-- NAS (A): " + NAS_TV_SHOWS + " --");
        List<String> renamedA = sanitizeNames(NAS_TV_SHOWS);
        System.out.println();
        System.out.println("-- Backup (B): " + BACKUP_TV_SHOWS + " --");
        List<String> renamedB = sanitizeNames(BACKUP_TV_SHOWS);

        System.out.println();
        System.out.println("=== Pass 2/3: reconciling TV shows (A -> B) ===");
        System.out.println();

        List<String> newlyAdded = new ArrayList<>();
        List<String> replaced = new ArrayList<>();
        List<String> orphansDeleted = new ArrayList<>();
        long[] upToDateCount = new long[1];

        reconcileDirectory(NAS_TV_SHOWS, BACKUP_TV_SHOWS, newlyAdded, replaced, orphansDeleted, upToDateCount);

        System.out.println();
        System.out.println("=====================================================");
        System.out.println("SUMMARY");
        System.out.println("=====================================================");
        printSection("Cruft deleted on NAS (A)", cruftA);
        printSection("Cruft deleted on Backup (B)", cruftB);
        printSection("Names sanitized on NAS (A)", renamedA);
        printSection("Names sanitized on Backup (B)", renamedB);
        printSection("New episodes/shows copied to Backup (B)", newlyAdded);
        printSection("Superseded files replaced on Backup (B)", replaced);
        printSection("Orphans deleted from Backup (B)", orphansDeleted);
        System.out.println();
        System.out.println("Files already up to date (no action): " + upToDateCount[0]);
        System.out.println("=====================================================");
    }

    /**
     * Mirrors one directory level of A onto the corresponding directory of
     * B (creating it if needed), reconciling files directly inside it, then
     * recurses into subdirectories that exist on A, and deletes (recursively)
     * any subdirectory on B with no corresponding subdirectory on A.
     */
    private static void reconcileDirectory(Path aDir, Path bDir, List<String> newlyAdded, List<String> replaced,
            List<String> orphansDeleted, long[] upToDateCount) throws IOException {
        Files.createDirectories(bDir);

        Map<String, List<Path>> filesByBaseNameA = groupFilesByBaseName(aDir);
        Map<String, List<Path>> filesByBaseNameB = groupFilesByBaseName(bDir);

        for (Map.Entry<String, List<Path>> entry : filesByBaseNameA.entrySet()) {
            List<Path> bFiles = filesByBaseNameB.remove(entry.getKey());
            for (Path aFile : entry.getValue()) {
                reconcileFile(aFile, bDir, bFiles, newlyAdded, replaced, upToDateCount);
            }
        }

        // Anything left in filesByBaseNameB has no matching base name on A at all.
        for (List<Path> orphanFiles : filesByBaseNameB.values()) {
            for (Path orphan : orphanFiles) {
                deleteFile(orphan, "Deleting orphan (B): ", orphansDeleted);
            }
        }

        List<Path> subdirsA = listSubdirectories(aDir);
        List<Path> subdirsB = listSubdirectories(bDir);
        Set<String> subdirNamesA = subdirsA.stream()
                .map(p -> p.getFileName().toString())
                .collect(Collectors.toSet());

        for (Path subdirA : subdirsA) {
            reconcileDirectory(subdirA, bDir.resolve(subdirA.getFileName()), newlyAdded, replaced, orphansDeleted,
                    upToDateCount);
        }

        for (Path subdirB : subdirsB) {
            if (!subdirNamesA.contains(subdirB.getFileName().toString())) {
                deleteDirectoryRecursively(subdirB, orphansDeleted);
            }
        }
    }

    /**
     * Reconciles a single file from A against whatever B has for the same
     * base name within the same directory (may be null/empty, one
     * same-extension match, one or more different-extension matches).
     */
    private static void reconcileFile(Path aFile, Path bDir, List<Path> bFiles, List<String> newlyAdded,
            List<String> replaced, long[] upToDateCount) throws IOException {
        String aExtension = extension(aFile);

        if (bFiles == null || bFiles.isEmpty()) {
            copyFile(aFile, bDir.resolve(aFile.getFileName()), "Adding new file (B<-A): ", newlyAdded);
            return;
        }

        Path sameExtensionMatch = null;
        for (Path bFile : bFiles) {
            if (extension(bFile).equals(aExtension)) {
                sameExtensionMatch = bFile;
                break;
            }
        }

        if (sameExtensionMatch == null) {
            // Extension mismatch: A always wins - drop every B variant, copy A's file over.
            for (Path bFile : bFiles) {
                deleteFile(bFile, "Deleting superseded, extension upgrade (B): ", replaced);
            }
            copyFile(aFile, bDir.resolve(aFile.getFileName()), "Adding upgraded file (B<-A): ", replaced);
            return;
        }

        FileTime aModified = Files.getLastModifiedTime(aFile);
        FileTime bModified = Files.getLastModifiedTime(sameExtensionMatch);

        if (aModified.compareTo(bModified) > 0) {
            for (Path bFile : bFiles) {
                deleteFile(bFile, "Deleting superseded, older timestamp (B): ", replaced);
            }
            copyFile(aFile, bDir.resolve(aFile.getFileName()), "Replacing with newer file (B<-A): ", replaced);
        } else {
            upToDateCount[0]++;
        }
    }

    private static void copyFile(Path source, Path dest, String logPrefix, List<String> record) {
        try {
            Files.copy(source, dest);
            System.out.println(logPrefix + dest);
            record.add(dest.toString());
        } catch (IOException e) {
            System.err.println("Failed to copy: " + source + " -> " + dest + " (" + e.getMessage() + ")");
        }
    }

    private static void deleteFile(Path file, String logPrefix, List<String> record) {
        try {
            System.out.println(logPrefix + file);
            Files.delete(file);
            record.add(file.toString());
        } catch (IOException e) {
            System.err.println("Failed to delete: " + file + " (" + e.getMessage() + ")");
        }
    }

    /**
     * Deletes a directory and everything under it (files logged individually
     * as orphans, then the now-empty directories removed bottom-up).
     */
    private static void deleteDirectoryRecursively(Path dir, List<String> orphansDeleted) throws IOException {
        try (Stream<Path> stream = Files.walk(dir)) {
            List<Path> entries = stream.sorted(Comparator.reverseOrder()).toList();
            for (Path entry : entries) {
                if (Files.isRegularFile(entry)) {
                    deleteFile(entry, "Deleting orphan (B): ", orphansDeleted);
                } else {
                    try {
                        Files.delete(entry);
                    } catch (IOException e) {
                        System.err.println("Failed to delete directory: " + entry + " (" + e.getMessage() + ")");
                    }
                }
            }
        }
    }

    private static List<Path> listSubdirectories(Path dir) throws IOException {
        try (Stream<Path> stream = Files.list(dir)) {
            return stream.filter(Files::isDirectory).toList();
        }
    }

    /**
     * Groups the regular files directly inside {@code dir} (not recursive)
     * by filename without extension.
     */
    private static Map<String, List<Path>> groupFilesByBaseName(Path dir) throws IOException {
        Map<String, List<Path>> byBaseName = new LinkedHashMap<>();

        try (Stream<Path> stream = Files.list(dir)) {
            List<Path> files = stream.filter(Files::isRegularFile).toList();
            for (Path file : files) {
                byBaseName.computeIfAbsent(baseName(file), k -> new ArrayList<>()).add(file);
            }
        }

        return byBaseName;
    }

    private static String baseName(Path file) {
        String name = file.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static String extension(Path file) {
        String name = file.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(dot + 1).toLowerCase() : "";
    }

    /**
     * Deletes every regular file anywhere under {@code root} whose name
     * starts with "._" (macOS AppleDouble resource-fork files) or is exactly
     * ".DS_Store".
     *
     * @return the paths deleted
     */
    private static List<String> deleteCruft(Path root) throws IOException {
        List<String> deleted = new ArrayList<>();

        try (Stream<Path> stream = Files.walk(root)) {
            List<Path> files = stream.filter(Files::isRegularFile)
                    .filter(TVShowSync::isCruft)
                    .toList();

            for (Path file : files) {
                deleteFile(file, "Deleting cruft: ", deleted);
            }
        }

        return deleted;
    }

    private static boolean isCruft(Path file) {
        String name = file.getFileName().toString();
        return name.startsWith("._") || name.equals(".DS_Store");
    }

    /**
     * Renames every file and directory under {@code root} (root itself
     * excluded) whose name needs sanitizing. Processed deepest-first so a
     * directory is only ever renamed after all of its descendants have
     * already been renamed using their original (still-valid) paths.
     *
     * @return "old -> new" relative-path entries for each rename
     */
    private static List<String> sanitizeNames(Path root) throws IOException {
        List<String> renamed = new ArrayList<>();

        try (Stream<Path> stream = Files.walk(root)) {
            List<Path> entries = stream
                    .filter(p -> !p.equals(root))
                    .sorted(Comparator.comparingInt(Path::getNameCount).reversed())
                    .toList();

            for (Path entry : entries) {
                String originalName = entry.getFileName().toString();
                String sanitizedName = sanitizeFileName(originalName);

                if (sanitizedName.equals(originalName)) {
                    continue;
                }

                Path target = entry.resolveSibling(sanitizedName);

                if (Files.exists(target)) {
                    System.err.println("Skipping rename, target already exists: " + target);
                    continue;
                }

                try {
                    Files.move(entry, target);
                    String relativeOld = root.relativize(entry).toString();
                    String relativeNew = root.relativize(target).toString();
                    System.out.println("Renamed: " + relativeOld + " -> " + relativeNew);
                    renamed.add(relativeOld + " -> " + relativeNew);
                } catch (IOException e) {
                    System.err.println("Failed to rename: " + entry + " (" + e.getMessage() + ")");
                }
            }
        }

        return renamed;
    }

    /**
     * Replaces characters that are reserved/illegal on Windows-style
     * (exFAT/NTFS) filesystems with safe look-alikes, and strips trailing
     * dots/spaces (also silently illegal on those filesystems), so the name
     * can be created there even when mounted on Linux.
     */
    private static String sanitizeFileName(String name) {
        String sanitized = name
                .replace("\"", "'")
                .replace("?", "")
                .replace(":", "-")
                .replace("*", "-")
                .replace("<", "(")
                .replace(">", ")")
                .replace("|", "-");

        int end = sanitized.length();
        while (end > 0 && (sanitized.charAt(end - 1) == '.' || sanitized.charAt(end - 1) == ' ')) {
            end--;
        }

        return sanitized.substring(0, end);
    }

    private static void printSection(String label, List<String> items) {
        System.out.println(label + ": " + items.size());
        for (String item : items) {
            System.out.println("  " + item);
        }
    }
}
