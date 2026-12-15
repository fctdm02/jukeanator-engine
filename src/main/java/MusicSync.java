import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * One-off recovery/sync utility.
 *
 * Pass 0 first sanitizes filenames on the NAS (A) wherever they contain a
 * character reserved on Windows-style (exFAT/NTFS) filesystems (" ? : * < > |),
 * e.g. {@code What's Up?.mp3} or {@code From "Armageddon" Soundtrack.mp3}.
 * This makes A's own filenames safe to write onto the external backup drive
 * (B), so the two drives end up with identical filenames once synced.
 *
 * Pass 1 then restores any file missing from A by copying it back from the
 * external backup drive (B) - undoes an accidental deletion under A.
 *
 * Pass 2 backs up any file present in A but missing from B, so the external
 * backup catches up with files added to A since the last backup.
 *
 * SAFETY: this program never deletes anything.
 * - Pass 0 only renames files (Files.move within the same directory); the
 *   content is never removed, and a rename is skipped if a file with the
 *   sanitized name already exists in that directory.
 * - Pass 1 and Pass 2 only copy a file when the destination path does not
 *   already exist - nothing is ever overwritten.
 */
public class MusicSync {

    private static final Path NAS_MUSIC = Paths.get("/mnt/readynas-media/Music");       // A
    private static final Path BACKUP_MUSIC = Paths.get("/media/lmuser/Expansion/Music"); // B

    public static void main(String[] args) throws IOException {
        if (!Files.isDirectory(NAS_MUSIC)) {
            System.err.println("Invalid directory: " + NAS_MUSIC);
            return;
        }
        if (!Files.isDirectory(BACKUP_MUSIC)) {
            System.err.println("Invalid directory: " + BACKUP_MUSIC);
            return;
        }

        System.out.println("=== Pass 0: sanitizing filenames on NAS (A) for exFAT/NTFS compatibility ===");
        System.out.println("Root: " + NAS_MUSIC);
        System.out.println();
        List<String> renamed = sanitizeFilenames(NAS_MUSIC);

        System.out.println();
        System.out.println("=== Pass 1: restoring files missing from NAS (A) using backup (B) ===");
        System.out.println("Source (B): " + BACKUP_MUSIC);
        System.out.println("Dest   (A): " + NAS_MUSIC);
        System.out.println();
        long[] scannedB = new long[1];
        List<String> restored = syncMissing(BACKUP_MUSIC, NAS_MUSIC, "Restoring (A<-B): ", scannedB);

        System.out.println();
        System.out.println("=== Pass 2: backing up files missing from backup (B) using NAS (A) ===");
        System.out.println("Source (A): " + NAS_MUSIC);
        System.out.println("Dest   (B): " + BACKUP_MUSIC);
        System.out.println();
        long[] scannedA = new long[1];
        List<String> backedUp = syncMissing(NAS_MUSIC, BACKUP_MUSIC, "Backing up (B<-A): ", scannedA);

        System.out.println();
        System.out.println("=====================================================");
        System.out.println("SUMMARY");
        System.out.println("=====================================================");
        System.out.println("Filenames sanitized on NAS (A): " + renamed.size());
        for (String r : renamed) {
            System.out.println("  " + r);
        }
        System.out.println();
        System.out.println("Files scanned under backup (B): " + scannedB[0]);
        System.out.println("Files scanned under NAS (A):    " + scannedA[0]);
        System.out.println();
        System.out.println("Restored to NAS (A) from backup (B): " + restored.size() + " file(s)");
        for (String f : restored) {
            System.out.println("  " + f);
        }
        System.out.println();
        System.out.println("Backed up to backup (B) from NAS (A): " + backedUp.size() + " file(s)");
        for (String f : backedUp) {
            System.out.println("  " + f);
        }
        System.out.println("=====================================================");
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
     * Walks every regular file under {@code sourceRoot}; for each one whose
     * corresponding relative path does not already exist under
     * {@code destRoot}, copies it there (creating parent directories as
     * needed). Never deletes or overwrites anything.
     *
     * @return the relative paths of files that were copied
     */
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
}
