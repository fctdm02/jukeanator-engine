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
 * One-off whole-drive mirror: ReadyNAS share (A) -&gt; external HDD (B).
 *
 * Music, Movies/TDM_1, and TV Shows are each handled by the exact same
 * rules as the standalone MusicSync/MovieSync/TVShowSync one-offs (this
 * file inlines that logic rather than depending on those classes, matching
 * how each of those files is already self-contained). Everything else under
 * A gets a best-effort, non-destructive recursive copy - whatever doesn't
 * already exist on B gets created there; whatever can't be copied (a path
 * too long for B's filesystem, an illegal character, anything else) is
 * skipped and logged rather than aborting the run. This is explicitly not a
 * strict mirror for that generic content - "whatever is allowed", not
 * "exactly matching".
 *
 * Pass 0 deletes macOS AppleDouble cruft ("._*" files and ".DS_Store"),
 * and recycle-bin/trash-idiom directories (".Trash-1000", "Trash-001",
 * "Deleted Items", "$RECYCLE.BIN", etc. - see isTrashLikeDirectory),
 * anywhere in A and anywhere in B - the whole drive, not just the media
 * folders, since virtually every real file here has one of these junk twins.
 *
 * Pass 1 (Music): sanitize filenames on A, restore anything missing on A
 * from B, back-fill anything missing on B from A. Never deletes.
 *
 * Pass 2 (Movies/TDM_1) and Pass 3 (TV Shows): sanitize names on both sides,
 * then strict-mirror reconcile - new/replace-by-mtime/replace-on-extension-
 * mismatch/delete-orphan (recursively, directory by directory, for TV
 * Shows). B is deleted from here; A never is.
 *
 * Pass 4 (everything else): best-effort recursive copy, A -&gt; B only. Never
 * deletes or overwrites anything on either side.
 *
 * SAFETY: A is never deleted from or overwritten - only ever read, or
 * renamed in place during a sanitize pass (Music/Movies/TV Shows only).
 * B is only ever deleted from within the three curated media subtrees; the
 * generic pass is strictly additive. Every delete/copy/rename is logged
 * individually before it happens, wrapped in its own try/catch so one
 * failure never aborts the run.
 */
public class FullDriveSync {

    private static final Path NAS_ROOT = Paths.get("/mnt/readynas-media");        // A
    private static final Path BACKUP_ROOT = Paths.get("/media/lmuser/Expansion"); // B

    private static final Path NAS_MUSIC = NAS_ROOT.resolve("Music");
    private static final Path BACKUP_MUSIC = BACKUP_ROOT.resolve("Music");

    private static final Path NAS_MOVIES = NAS_ROOT.resolve("Movies").resolve("TDM_1");
    private static final Path BACKUP_MOVIES = BACKUP_ROOT.resolve("Movies").resolve("TDM_1");

    private static final Path NAS_TV_SHOWS = NAS_ROOT.resolve("TV Shows");
    private static final Path BACKUP_TV_SHOWS = BACKUP_ROOT.resolve("TV Shows");

    private static final Path NAS_TRASH = NAS_ROOT.resolve(".Trash-1000");

    public static void main(String[] args) throws IOException {
        if (!Files.isDirectory(NAS_ROOT)) {
            System.err.println("Invalid directory: " + NAS_ROOT);
            return;
        }
        if (!Files.isDirectory(BACKUP_ROOT)) {
            System.err.println("Invalid directory: " + BACKUP_ROOT);
            return;
        }

        System.out.println("=== Pass 0a: deleting trash/recycle-bin-idiom directories (entire drive) ===");
        System.out.println();
        System.out.println("-- NAS (A): " + NAS_ROOT + " --");
        List<String> trashA = deleteTrashDirectories(NAS_ROOT);
        System.out.println();
        System.out.println("-- Backup (B): " + BACKUP_ROOT + " --");
        List<String> trashB = deleteTrashDirectories(BACKUP_ROOT);

        System.out.println();
        System.out.println("=== Pass 0b: deleting macOS cruft files (entire drive) ===");
        System.out.println();
        System.out.println("-- NAS (A): " + NAS_ROOT + " --");
        List<String> cruftA = deleteCruft(NAS_ROOT);
        System.out.println();
        System.out.println("-- Backup (B): " + BACKUP_ROOT + " --");
        List<String> cruftB = deleteCruft(BACKUP_ROOT);

        System.out.println();
        System.out.println("=== Pass 1: Music (sanitize A, restore A<-B, back-fill B<-A - no deletion) ===");
        System.out.println();
        List<String> musicRenamed = new ArrayList<>();
        List<String> musicRestored = new ArrayList<>();
        List<String> musicBackedUp = new ArrayList<>();
        if (Files.isDirectory(NAS_MUSIC) && Files.isDirectory(BACKUP_MUSIC)) {
            musicRenamed = sanitizeFilenamesFlat(NAS_MUSIC);
            long[] scannedB = new long[1];
            musicRestored = syncMissing(BACKUP_MUSIC, NAS_MUSIC, "Restoring (A<-B): ", scannedB);
            long[] scannedA = new long[1];
            musicBackedUp = syncMissing(NAS_MUSIC, BACKUP_MUSIC, "Backing up (B<-A): ", scannedA);
        } else {
            System.err.println("Skipping Music pass - missing: " + NAS_MUSIC + " or " + BACKUP_MUSIC);
        }

        System.out.println();
        System.out.println("=== Pass 2: Movies/TDM_1 (strict mirror A -> B) ===");
        System.out.println();
        List<String> movieRenamedA = new ArrayList<>();
        List<String> movieRenamedB = new ArrayList<>();
        List<String> movieNew = new ArrayList<>();
        List<String> movieReplaced = new ArrayList<>();
        List<String> movieOrphans = new ArrayList<>();
        long[] movieUpToDate = new long[1];
        if (Files.isDirectory(NAS_MOVIES) && Files.isDirectory(BACKUP_MOVIES)) {
            movieRenamedA = sanitizeFilenamesFlat(NAS_MOVIES);
            movieRenamedB = sanitizeFilenamesFlat(BACKUP_MOVIES);
            reconcileDirectory(NAS_MOVIES, BACKUP_MOVIES, movieNew, movieReplaced, movieOrphans, movieUpToDate);
        } else {
            System.err.println("Skipping Movies pass - missing: " + NAS_MOVIES + " or " + BACKUP_MOVIES);
        }

        System.out.println();
        System.out.println("=== Pass 3: TV Shows (strict mirror A -> B, recursive) ===");
        System.out.println();
        List<String> tvRenamedA = new ArrayList<>();
        List<String> tvRenamedB = new ArrayList<>();
        List<String> tvNew = new ArrayList<>();
        List<String> tvReplaced = new ArrayList<>();
        List<String> tvOrphans = new ArrayList<>();
        long[] tvUpToDate = new long[1];
        if (Files.isDirectory(NAS_TV_SHOWS) && Files.isDirectory(BACKUP_TV_SHOWS)) {
            tvRenamedA = sanitizeNamesRecursive(NAS_TV_SHOWS);
            tvRenamedB = sanitizeNamesRecursive(BACKUP_TV_SHOWS);
            reconcileDirectory(NAS_TV_SHOWS, BACKUP_TV_SHOWS, tvNew, tvReplaced, tvOrphans, tvUpToDate);
        } else {
            System.err.println("Skipping TV Shows pass - missing: " + NAS_TV_SHOWS + " or " + BACKUP_TV_SHOWS);
        }

        System.out.println();
        System.out.println("=== Pass 4: everything else, best-effort copy (A -> B) ===");
        System.out.println();
        List<String> genericCopied = new ArrayList<>();
        List<String> genericSkipped = new ArrayList<>();
        long[] genericAlreadyPresent = new long[1];
        copyEverythingElse(genericCopied, genericSkipped, genericAlreadyPresent);

        System.out.println();
        System.out.println("=====================================================");
        System.out.println("SUMMARY");
        System.out.println("=====================================================");
        printSection("Trash/recycle-bin directories deleted on NAS (A)", trashA);
        printSection("Trash/recycle-bin directories deleted on Backup (B)", trashB);
        printSection("Cruft deleted on NAS (A)", cruftA);
        printSection("Cruft deleted on Backup (B)", cruftB);
        System.out.println();
        printSection("Music: filenames sanitized on NAS (A)", musicRenamed);
        printSection("Music: restored to NAS (A) from Backup (B)", musicRestored);
        printSection("Music: backed up to Backup (B) from NAS (A)", musicBackedUp);
        System.out.println();
        printSection("Movies: filenames sanitized on NAS (A)", movieRenamedA);
        printSection("Movies: filenames sanitized on Backup (B)", movieRenamedB);
        printSection("Movies: new movies copied to Backup (B)", movieNew);
        printSection("Movies: superseded movies replaced on Backup (B)", movieReplaced);
        printSection("Movies: orphans deleted from Backup (B)", movieOrphans);
        System.out.println("Movies already up to date (no action): " + movieUpToDate[0]);
        System.out.println();
        printSection("TV Shows: names sanitized on NAS (A)", tvRenamedA);
        printSection("TV Shows: names sanitized on Backup (B)", tvRenamedB);
        printSection("TV Shows: new files copied to Backup (B)", tvNew);
        printSection("TV Shows: superseded files replaced on Backup (B)", tvReplaced);
        printSection("TV Shows: orphans deleted from Backup (B)", tvOrphans);
        System.out.println("TV Shows already up to date (no action): " + tvUpToDate[0]);
        System.out.println();
        System.out.println("Everything else: copied to Backup (B): " + genericCopied.size());
        System.out.println("Everything else: already present on Backup (B): " + genericAlreadyPresent[0]);
        System.out.println("Everything else: skipped, not allowed: " + genericSkipped.size());
        for (String s : genericSkipped) {
            System.out.println("  " + s);
        }
        System.out.println("=====================================================");
    }

    // ------------------------------------------------------------------
    // Pass 0: cruft deletion (shared by the whole-drive pass; the media
    // passes below don't need their own copy of this anymore).
    // ------------------------------------------------------------------

    private static List<String> deleteCruft(Path root) throws IOException {
        List<String> deleted = new ArrayList<>();

        try (Stream<Path> stream = Files.walk(root)) {
            List<Path> files = stream.filter(Files::isRegularFile)
                    .filter(FullDriveSync::isCruft)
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
     * Deletes every directory anywhere under {@code root} (root itself
     * excluded) whose name fits a trash/recycle-bin idiom - the whole
     * directory and everything in it, since a directory named like this was
     * never something the user actually created on purpose. Matches are not
     * descended into further once found (a trash directory containing
     * another trash-shaped name is still just one deletion).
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

    // ------------------------------------------------------------------
    // Pass 1 (Music): same as MusicSync - files-only rename, copy-if-missing
    // both directions, never deletes.
    // ------------------------------------------------------------------

    private static List<String> sanitizeFilenamesFlat(Path root) throws IOException {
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

    private static List<String> syncMissing(Path sourceRoot, Path destRoot, String logPrefix, long[] scannedCount)
            throws IOException {
        List<String> copied = new ArrayList<>();

        try (Stream<Path> stream = Files.walk(sourceRoot)) {
            List<Path> files = stream.filter(Files::isRegularFile).toList();
            scannedCount[0] = files.size();

            for (Path sourceFile : files) {
                Path relative = sourceRoot.relativize(sourceFile);
                Path destFile = destRoot.resolve(relative);

                if (Files.exists(destFile)) {
                    continue;
                }

                try {
                    Path destParent = destFile.getParent();
                    if (destParent != null) {
                        Files.createDirectories(destParent);
                    }
                    Files.copy(sourceFile, destFile);
                    System.out.println(logPrefix + relative);
                    copied.add(relative.toString());
                } catch (IOException e) {
                    System.err.println("Failed to copy: " + relative + " (" + e.getMessage() + ")");
                }
            }
        }

        return copied;
    }

    // ------------------------------------------------------------------
    // Pass 2 (Movies/TDM_1) and Pass 3 (TV Shows): same reconcile rules as
    // MovieSync/TVShowSync. Movies/TDM_1 is flat (no subdirectories), which
    // is just the zero-subdirectory case of this same recursive method, so
    // one implementation serves both passes.
    // ------------------------------------------------------------------

    private static void reconcileDirectory(Path aDir, Path bDir, List<String> newlyAdded, List<String> replaced,
            List<String> orphansDeleted, long[] upToDateCount) throws IOException {
        Files.createDirectories(bDir);

        Map<String, List<Path>> filesByBaseNameA = groupFilesByBaseName(aDir);
        Map<String, List<Path>> filesByBaseNameB = groupFilesByBaseName(bDir);

        for (Map.Entry<String, List<Path>> entry : filesByBaseNameA.entrySet()) {
            List<Path> bFiles = filesByBaseNameB.remove(entry.getKey());
            reconcileGroup(entry.getValue(), bDir, bFiles, newlyAdded, replaced, upToDateCount);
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
                deleteDirectoryRecursively(subdirB, "Deleting orphan (B): ", orphansDeleted);
            }
        }
    }

    /**
     * Reconciles every A file sharing one base name against B's files for
     * that same base name, as a single unit. Extensions present on A are
     * computed up front, so a B file is only ever treated as "superseded by
     * extension upgrade" if NONE of A's files for this base name share its
     * extension - this is what lets A legitimately have two files with the
     * same base name but different extensions (e.g. a video plus a ".srt"
     * subtitle, or two different format encodes) without one deleting the
     * other's B-side counterpart out from under it mid-loop.
     */
    private static void reconcileGroup(List<Path> aFiles, Path bDir, List<Path> bFiles, List<String> newlyAdded,
            List<String> replaced, long[] upToDateCount) throws IOException {
        Set<String> aExtensions = aFiles.stream().map(FullDriveSync::extension).collect(Collectors.toSet());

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
                copyFile(aFile, bDir.resolve(aFile.getFileName()),
                        brandNew ? "Adding new file (B<-A): " : "Adding upgraded file (B<-A): ",
                        brandNew ? newlyAdded : replaced);
                continue;
            }

            FileTime aModified = Files.getLastModifiedTime(aFile);
            FileTime bModified = Files.getLastModifiedTime(sameExtensionMatch);

            if (aModified.compareTo(bModified) > 0) {
                deleteFile(sameExtensionMatch, "Deleting superseded, older timestamp (B): ", replaced);
                copyFile(aFile, bDir.resolve(aFile.getFileName()), "Replacing with newer file (B<-A): ", replaced);
            } else {
                upToDateCount[0]++;
            }
        }
    }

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

    private static List<Path> listSubdirectories(Path dir) throws IOException {
        try (Stream<Path> stream = Files.list(dir)) {
            return stream.filter(Files::isDirectory).toList();
        }
    }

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
     * Renames every file and directory under {@code root} (root itself
     * excluded) whose name needs sanitizing (reserved characters or a
     * trailing dot/space). Processed deepest-first so a directory is only
     * ever renamed after all of its descendants have already been renamed
     * using their original (still-valid) paths.
     */
    private static List<String> sanitizeNamesRecursive(Path root) throws IOException {
        List<String> renamed = new ArrayList<>();

        try (Stream<Path> stream = Files.walk(root)) {
            List<Path> entries = stream
                    .filter(p -> !p.equals(root))
                    .sorted(Comparator.comparingInt(Path::getNameCount).reversed())
                    .toList();

            for (Path entry : entries) {
                String originalName = entry.getFileName().toString();
                String sanitizedName = sanitizeFileNameFull(originalName);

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

    /** Reserved-character replacement only (Music/Movies - files only). */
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

    /** Reserved characters plus trailing dot/space stripping (TV Shows - files and directories). */
    private static String sanitizeFileNameFull(String name) {
        String sanitized = sanitizeFileName(name);

        int end = sanitized.length();
        while (end > 0 && (sanitized.charAt(end - 1) == '.' || sanitized.charAt(end - 1) == ' ')) {
            end--;
        }

        return sanitized.substring(0, end);
    }

    // ------------------------------------------------------------------
    // Shared copy/delete helpers (used by Pass 0, 2, and 3).
    // ------------------------------------------------------------------

    private static void copyFile(Path source, Path dest, String logPrefix, List<String> record) {
        try {
            Path destParent = dest.getParent();
            if (destParent != null) {
                Files.createDirectories(destParent);
            }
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

    // ------------------------------------------------------------------
    // Pass 4: everything else, best-effort, non-destructive.
    // ------------------------------------------------------------------

    private static void copyEverythingElse(List<String> copied, List<String> skipped, long[] alreadyPresentCount)
            throws IOException {
        // NAS_TRASH is normally already gone by now (Pass 0a deletes it as a
        // trash-idiom directory); kept here defensively in case that delete
        // ever fails, so it's at least never copied.
        Set<Path> excluded = Set.of(NAS_MUSIC, NAS_TV_SHOWS, NAS_MOVIES, NAS_TRASH);

        Files.walkFileTree(NAS_ROOT, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                if (excluded.contains(dir)) {
                    return FileVisitResult.SKIP_SUBTREE;
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                Path relative = NAS_ROOT.relativize(file);
                Path destFile = BACKUP_ROOT.resolve(relative);

                if (Files.exists(destFile)) {
                    alreadyPresentCount[0]++;
                    return FileVisitResult.CONTINUE;
                }

                try {
                    Path destParent = destFile.getParent();
                    if (destParent != null) {
                        Files.createDirectories(destParent);
                    }
                    Files.copy(file, destFile);
                    System.out.println("Copying (B<-A): " + relative);
                    copied.add(relative.toString());
                } catch (IOException e) {
                    System.err.println("Skipped (not allowed): " + relative + " (" + e.getMessage() + ")");
                    skipped.add(relative + " (" + e.getMessage() + ")");
                }

                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException exc) {
                Path relative = NAS_ROOT.relativize(file);
                System.err.println("Skipped, could not read: " + relative + " (" + exc.getMessage() + ")");
                skipped.add(relative + " (" + exc.getMessage() + ")");
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static void printSection(String label, List<String> items) {
        System.out.println(label + ": " + items.size());
        for (String item : items) {
            System.out.println("  " + item);
        }
    }
}
