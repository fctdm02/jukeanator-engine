package com.djt.jukeanator_engine.domain.useractivity.config;

import static java.util.Objects.requireNonNull;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import com.djt.jukeanator_engine.domain.common.model.utils.ObjectMappers;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The usernames and client IP addresses whose activity the admin activity page hides when "Hide
 * internal activity" is checked (the owner's own testing). Kept as a small JSON file in the data
 * directory so it works with either repository type and needs no schema change.
 */
public class ActivityExclusionStore {

  static final String FILENAME = "user-activity-exclusions.json";

  /** The list used until one is saved. */
  public static final ActivityExclusions DEFAULTS =
      new ActivityExclusions(List.of("tmyers1@yahoo.com"), List.of("99.23.30.90"));

  /** Usernames are matched whole and ignoring case; addresses exactly. */
  public record ActivityExclusions(List<String> usernames, List<String> clientAddresses) {

    public ActivityExclusions {
      usernames = usernames == null ? List.of() : List.copyOf(usernames);
      clientAddresses = clientAddresses == null ? List.of() : List.copyOf(clientAddresses);
    }
  }

  private static final ObjectMapper MAPPER = ObjectMappers.create();

  private final Path file;

  public ActivityExclusionStore(String dataDir) {
    requireNonNull(dataDir, "dataDir cannot be null");
    this.file = Path.of(dataDir, FILENAME);
  }

  /** The saved list, or {@link #DEFAULTS} when none has been saved. */
  public synchronized ActivityExclusions load() {
    if (!Files.exists(file)) {
      return DEFAULTS;
    }
    try {
      return MAPPER.readValue(Files.readString(file, StandardCharsets.UTF_8),
          ActivityExclusions.class);
    } catch (IOException e) {
      throw new UncheckedIOException("Could not read " + file, e);
    }
  }

  public synchronized void save(ActivityExclusions exclusions) {
    requireNonNull(exclusions, "exclusions cannot be null");
    try {
      Files.createDirectories(file.toAbsolutePath().getParent());
      Path temp = file.resolveSibling(FILENAME + ".tmp");
      Files.writeString(temp, MAPPER.writerWithDefaultPrettyPrinter()
          .writeValueAsString(exclusions), StandardCharsets.UTF_8);
      Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING,
          StandardCopyOption.ATOMIC_MOVE);
    } catch (IOException e) {
      throw new UncheckedIOException("Could not write " + file, e);
    }
  }
}
