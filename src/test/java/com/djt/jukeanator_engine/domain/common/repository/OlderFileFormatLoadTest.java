package com.djt.jukeanator_engine.domain.common.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import com.djt.jukeanator_engine.domain.location.model.LocationEntity;
import com.djt.jukeanator_engine.domain.location.model.LocationRootEntity;
import com.djt.jukeanator_engine.domain.location.repository.LocationRepositoryFileSystemImpl;
import com.djt.jukeanator_engine.domain.user.model.UserEntity;
import com.djt.jukeanator_engine.domain.user.model.UserRootEntity;
import com.djt.jukeanator_engine.domain.user.repository.UserRepositoryFileSystemImpl;

/**
 * A data file written by an older build lacks the properties a newer build added. It must load
 * intact, with those properties absent, rather than be moved aside as {@code .stale-*} and replaced
 * by an empty aggregate (which wiped users, their credits, and the location logo on upgrades).
 */
class OlderFileFormatLoadTest {

  @Test
  void usersFile_missingRecentlyAddedProperties_loadsIntact(@TempDir Path dataDir)
      throws Exception {

    // No passwordResetTokenHash / passwordResetTokenExpiresAt / refreshTokens on the user, and no
    // songCreditUsages / addFundsTransactions on the location account.
    Files.writeString(dataDir.resolve(UserRootEntity.USER_LIST_FILENAME), """
        {
          "users" : [ {
            "persistentIdentity" : 7,
            "firstName" : "Pat",
            "lastName" : "Patron",
            "emailAddress" : "pat@example.com",
            "passwordHash" : "hash",
            "searchHistory" : [ ],
            "locationAccounts" : [ {
              "persistentIdentity" : 1,
              "locationId" : 1,
              "numCredits" : 12,
              "songPlayHistory" : [ ],
              "playlists" : [ ]
            } ],
            "role" : "ROLE_USER",
            "status" : "ACTIVE",
            "verificationTokenHash" : null,
            "verificationTokenExpiresAt" : null
          } ]
        }
        """, StandardCharsets.UTF_8);

    UserRootEntity root = new UserRepositoryFileSystemImpl(dataDir.toString())
        .loadAggregateRoot(UserRootEntity.USER_LIST_FILENAME);

    assertEquals(1, root.getUsers().size());
    UserEntity user = root.getUserByEmailAddressNullIfNotExists("pat@example.com");
    assertEquals(12, user.getNumCredits(Integer.valueOf(1)));
    assertNoStaleFiles(dataDir);
  }

  @Test
  void locationsFile_missingRecentlyAddedProperties_keepsLogo(@TempDir Path dataDir)
      throws Exception {

    // No isGeoFenced / apiKeyLookup / displayCurrencyForCost.
    Files.writeString(dataDir.resolve(LocationRootEntity.LOCATION_LIST_FILENAME), """
        {
          "locations" : [ {
            "persistentIdentity" : 1,
            "name" : "Rock On Third",
            "logoName" : "RockOnThirdLogo.jpg",
            "latitude" : 42.3314,
            "longitude" : -83.0458,
            "apiKeyHash" : null,
            "status" : "PENDING",
            "lastSeenAt" : null,
            "libraryLastSyncedAt" : null
          } ]
        }
        """, StandardCharsets.UTF_8);

    LocationRootEntity root = new LocationRepositoryFileSystemImpl(dataDir.toString())
        .loadAggregateRoot(LocationRootEntity.LOCATION_LIST_FILENAME);

    assertEquals(1, root.getLocations().size());
    LocationEntity location = root.getLocationByIdNullIfNotExists(Integer.valueOf(1));
    assertEquals("Rock On Third", location.getName());
    assertEquals("RockOnThirdLogo.jpg", location.getLogoName());
    assertNoStaleFiles(dataDir);
  }

  private static void assertNoStaleFiles(Path dataDir) throws Exception {
    try (Stream<Path> files = Files.list(dataDir)) {
      assertTrue(files.noneMatch(p -> p.getFileName().toString().contains(".stale-")),
          "older-format file was quarantined");
    }
  }
}
