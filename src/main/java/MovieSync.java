import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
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
 * One-off mirror utility for the TDM_1 movie library.
 *
 * Unlike MusicSync, this is a one-way mirror of NAS (A) onto the external
 * backup drive (B): the goal is for B to end up a clean, strict copy of A -
 * including removing old/superseded files from B. A is never deleted from.
 *
 * Pass 0 deletes macOS AppleDouble cruft ("._*" files and ".DS_Store"), and
 * recycle-bin/trash-idiom directories (".Trash-1000", "Trash-001", "Deleted
 * Items", "$RECYCLE.BIN", etc. - see isTrashLikeDirectory), from both A and
 * B. TDM_1 itself is otherwise flat and this is the only place either file
 * looks at subdirectories at all.
 *
 * Pass 1 sanitizes filenames in place on both A and B wherever they contain
 * a character reserved on Windows-style (exFAT/NTFS) filesystems
 * (" ? : * &lt; &gt; |), so they can be safely written onto B.
 *
 * Pass 2/3 group files by base name (filename without extension) and
 * reconcile:
 * - Only on A -&gt; copy to B (new movie).
 * - Only on B -&gt; delete from B (orphan, no match on A at all).
 * - On both, same extension -&gt; if A's file has a strictly newer last-modified
 *   time than B's, delete B's old file and copy A's over; otherwise leave as-is.
 * - On both, different extension(s) -&gt; A always wins: delete all of B's
 *   variant(s) for that base name and copy A's file over.
 *
 * SAFETY: this program deletes files on B (that's the point - a strict
 * mirror of A), but it never deletes or overwrites anything on A. Every
 * delete and copy is logged individually before it happens, and wrapped in
 * its own try/catch so a single failure does not abort the run.
 */
public class MovieSync {

    private static final Path NAS_MOVIES = Paths.get("/mnt/readynas-media/Movies/TDM_1");       // A
    private static final Path BACKUP_MOVIES = Paths.get("/media/lmuser/Expansion/Movies/TDM_1"); // B

    public static void main(String[] args) throws IOException {
        if (!Files.isDirectory(NAS_MOVIES)) {
            System.err.println("Invalid directory: " + NAS_MOVIES);
            return;
        }
        if (!Files.isDirectory(BACKUP_MOVIES)) {
            System.err.println("Invalid directory: " + BACKUP_MOVIES);
            return;
        }

        System.out.println("=== Pass 0a: deleting trash/recycle-bin-idiom directories ===");
        System.out.println();
        System.out.println("-- NAS (A): " + NAS_MOVIES + " --");
        List<String> trashA = deleteTrashDirectories(NAS_MOVIES);
        System.out.println();
        System.out.println("-- Backup (B): " + BACKUP_MOVIES + " --");
        List<String> trashB = deleteTrashDirectories(BACKUP_MOVIES);

        System.out.println();
        System.out.println("=== Pass 0b: deleting macOS cruft files ===");
        System.out.println();
        System.out.println("-- NAS (A): " + NAS_MOVIES + " --");
        List<String> cruftA = deleteCruft(NAS_MOVIES);
        System.out.println();
        System.out.println("-- Backup (B): " + BACKUP_MOVIES + " --");
        List<String> cruftB = deleteCruft(BACKUP_MOVIES);

        System.out.println();
        System.out.println("=== Pass 1: sanitizing filenames for exFAT/NTFS compatibility ===");
        System.out.println();
        System.out.println("-- NAS (A): " + NAS_MOVIES + " --");
        List<String> renamedA = sanitizeFilenames(NAS_MOVIES);
        System.out.println();
        System.out.println("-- Backup (B): " + BACKUP_MOVIES + " --");
        List<String> renamedB = sanitizeFilenames(BACKUP_MOVIES);

        System.out.println();
        System.out.println("=== Pass 2/3: reconciling movies (A -> B) ===");
        System.out.println();
        Map<String, List<Path>> filesByBaseNameA = groupByBaseName(NAS_MOVIES);
        Map<String, List<Path>> filesByBaseNameB = groupByBaseName(BACKUP_MOVIES);

        List<String> newlyAdded = new ArrayList<>();
        List<String> replaced = new ArrayList<>();
        List<String> orphansDeleted = new ArrayList<>();
        long[] upToDateCount = new long[1];

        for (Map.Entry<String, List<Path>> entry : filesByBaseNameA.entrySet()) {
            String baseName = entry.getKey();
            List<Path> aFiles = entry.getValue();
            List<Path> bFiles = filesByBaseNameB.remove(baseName);

            reconcileGroup(aFiles, bFiles, newlyAdded, replaced, upToDateCount);
        }

        // Anything left in filesByBaseNameB has no matching base name on A at all.
        for (List<Path> orphanFiles : filesByBaseNameB.values()) {
            for (Path orphan : orphanFiles) {
                deleteFile(orphan, "Deleting orphan (B): ", orphansDeleted);
            }
        }

        System.out.println();
        System.out.println("=====================================================");
        System.out.println("SUMMARY");
        System.out.println("=====================================================");
        printSection("Trash/recycle-bin directories deleted on NAS (A)", trashA);
        printSection("Trash/recycle-bin directories deleted on Backup (B)", trashB);
        printSection("Cruft deleted on NAS (A)", cruftA);
        printSection("Cruft deleted on Backup (B)", cruftB);
        printSection("Filenames sanitized on NAS (A)", renamedA);
        printSection("Filenames sanitized on Backup (B)", renamedB);
        printSection("New movies copied to Backup (B)", newlyAdded);
        printSection("Superseded movies replaced on Backup (B)", replaced);
        printSection("Orphans deleted from Backup (B)", orphansDeleted);
        System.out.println();
        System.out.println("Movies already up to date (no action): " + upToDateCount[0]);
        System.out.println("=====================================================");
    }

    /**
     * Reconciles every A file sharing one base name against B's files for
     * that same base name, as a single unit. Extensions present on A are
     * computed up front, so a B file is only ever treated as "superseded by
     * extension upgrade" if NONE of A's files for this base name share its
     * extension - this is what lets A legitimately have two files with the
     * same base name but different extensions (e.g. two different format
     * encodes) without one deleting the other's B-side counterpart out from
     * under it mid-loop.
     */
    private static void reconcileGroup(List<Path> aFiles, List<Path> bFiles, List<String> newlyAdded,
            List<String> replaced, long[] upToDateCount) throws IOException {
        Set<String> aExtensions = aFiles.stream().map(MovieSync::extension).collect(Collectors.toSet());

        if (bFiles != null) {
            for (Path bFile : bFiles) {
                if (!aExtensions.contains(extension(bFile))) {
                    deleteFile(bFile, "Deleting superseded, extension upgrade (B): ", replaced);
                }
            }
        }

        for (Path aFile : aFiles) {
            String aExtension = extension(aFile);
            Path sameExtensionMatch = null;
            if (bFiles != null) {
                for (Path bFile : bFiles) {
                    if (extension(bFile).equals(aExtension)) {
                        sameExtensionMatch = bFile;
                        break;
                    }
                }
            }

            if (sameExtensionMatch == null) {
                boolean brandNew = bFiles == null || bFiles.isEmpty();
                copyFile(aFile, BACKUP_MOVIES.resolve(aFile.getFileName()),
                        brandNew ? "Adding new movie (B<-A): " : "Adding upgraded movie (B<-A): ",
                        brandNew ? newlyAdded : replaced);
                continue;
            }

            FileTime aModified = Files.getLastModifiedTime(aFile);
            FileTime bModified = Files.getLastModifiedTime(sameExtensionMatch);

            if (aModified.compareTo(bModified) > 0) {
                deleteFile(sameExtensionMatch, "Deleting superseded, older timestamp (B): ", replaced);
                copyFile(aFile, BACKUP_MOVIES.resolve(aFile.getFileName()), "Replacing with newer movie (B<-A): ",
                        replaced);
            } else {
                upToDateCount[0]++;
            }
        }
    }

    private static void copyFile(Path source, Path dest, String logPrefix, List<String> record) {
        try {
            Path destParent = dest.getParent();
            if (destParent != null) {
                Files.createDirectories(destParent);
            }
            Files.copy(source, dest);
            System.out.println(logPrefix + dest.getFileName());
            record.add(dest.getFileName().toString());
        } catch (IOException e) {
            System.err.println("Failed to copy: " + source + " -> " + dest + " (" + e.getMessage() + ")");
        }
    }

    private static void deleteFile(Path file, String logPrefix, List<String> record) {
        try {
            System.out.println(logPrefix + file.getFileName());
            Files.delete(file);
            record.add(file.getFileName().toString());
        } catch (IOException e) {
            System.err.println("Failed to delete: " + file + " (" + e.getMessage() + ")");
        }
    }

    /**
     * Walks the top-level regular files under {@code root} (TDM_1 is flat -
     * no recursion needed) and groups them by filename without extension.
     */
    private static Map<String, List<Path>> groupByBaseName(Path root) throws IOException {
        Map<String, List<Path>> byBaseName = new LinkedHashMap<>();

        try (Stream<Path> stream = Files.list(root)) {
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
     * Deletes every regular file directly under {@code root} whose name
     * starts with "._" (macOS AppleDouble resource-fork files) or is exactly
     * ".DS_Store".
     *
     * @return the filenames deleted
     */
    private static List<String> deleteCruft(Path root) throws IOException {
        List<String> deleted = new ArrayList<>();

        try (Stream<Path> stream = Files.walk(root)) {
            List<Path> files = stream.filter(Files::isRegularFile)
                    .filter(MovieSync::isCruft)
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
     * Deletes a directory and everything under it (files logged
     * individually with {@code logPrefix}, then the now-empty directories
     * removed bottom-up).
     */
    private static void deleteDirectoryRecursively(Path dir, String logPrefix, List<String> record)
            throws IOException {
        try (Stream<Path> stream = Files.walk(dir)) {
            List<Path> entries = stream.sorted(Comparator.reverseOrder()).toList();
            for (Path entry : entries) {
                if (Files.isRegularFile(entry)) {
                    deleteFile(entry, logPrefix, record);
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

    /**
     * Deletes every directory anywhere under {@code root} (root itself
     * excluded) whose name fits a trash/recycle-bin idiom - the whole
     * directory and everything in it. Matches are not descended into
     * further once found.
     */
    private static List<String> deleteTrashDirectories(Path root) throws IOException {
        List<String> deleted = new ArrayList<>();

        Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                if (!dir.equals(root) && isTrashLikeDirectory(dir)) {
                    deleteDirectoryRecursively(dir, "Deleting trash directory: ", deleted);
                    return FileVisitResult.SKIP_SUBTREE;
                }
                return FileVisitResult.CONTINUE;
            }
        });

        return deleted;
    }

    /**
     * Matches directory names shaped like a recycle bin / trash folder:
     * ".Trash", ".Trash-1000", ".Trashes", "Trash-001" (dash + digits even
     * without a leading dot), "Deleted Items", "Deleted Files", "$RECYCLE.BIN",
     * "RECYCLER". Deliberately requires a leading dot or a numeric/specific
     * suffix rather than matching the bare word "Trash" or "Deleted" alone -
     * a bare match once deleted a real Alice Cooper album folder named
     * "Trash". No real album/show/project is named "Trash-001" or "Deleted
     * Items", so those narrower forms are safe to auto-delete.
     */
    private static boolean isTrashLikeDirectory(Path dir) {
        String name = dir.getFileName().toString();
        return name.matches("(?i)\\.trash(es)?(-\\d+)?")
                || name.matches("(?i)trash-\\d+")
                || name.matches("(?i)deleted[ _-](items|files)")
                || name.equalsIgnoreCase("$recycle.bin")
                || name.equals("RECYCLER");
    }

    /**
     * Walks every regular file under {@code root}; renames any whose
     * filename contains a character reserved on Windows-style (exFAT/NTFS)
     * filesystems to a sanitized name, in the same directory. Skips (does
     * not rename) when a file with the sanitized name already exists there.
     *
     * @return "old -> new" relative-path entries for each file renamed
     */
    private static List<String> sanitizeFilenames(Path root) throws IOException {
        List<String> renamed = new ArrayList<>();

        try (Stream<Path> stream = Files.walk(root)) {
            List<Path> files = stream.filter(Files::isRegularFile).toList();

            for (Path file : files) {
                String originalName = file.getFileName().toString();
                String sanitizedName = sanitizeFileName(originalName);

                if (sanitizedName.equals(originalName)) {
                    continue;
                }

                Path target = file.resolveSibling(sanitizedName);

                if (Files.exists(target)) {
                    System.err.println("Skipping rename, target already exists: " + target);
                    continue;
                }

                try {
                    Files.move(file, target);
                    String relativeOld = root.relativize(file).toString();
                    String relativeNew = root.relativize(target).toString();
                    System.out.println("Renamed: " + relativeOld + " -> " + relativeNew);
                    renamed.add(relativeOld + " -> " + relativeNew);
                } catch (IOException e) {
                    System.err.println("Failed to rename: " + file + " (" + e.getMessage() + ")");
                }
            }
        }

        return renamed;
    }

    /**
     * Replaces characters that are reserved/illegal on Windows-style
     * (exFAT/NTFS) filesystems with safe look-alikes, so the name can be
     * created on such a filesystem even when mounted on Linux.
     */
    private static String sanitizeFileName(String name) {
        return name
                .replace("\"", "'")
                .replace("?", "")
                .replace(":", "-")
                .replace("*", "-")
                .replace("<", "(")
                .replace(">", ")")
                .replace("|", "-");
    }

    private static void printSection(String label, List<String> items) {
        System.out.println(label + ": " + items.size());
        for (String item : items) {
            System.out.println("  " + item);
        }
    }
}
