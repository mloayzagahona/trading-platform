package com.melg.trading.marketdata.governance;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

public record PurgeInventory(List<Location> locations) {
  private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_-]{0,63}");

  public PurgeInventory {
    locations = List.copyOf(locations);
    Set<String> ids = new HashSet<>();
    for (Location location : locations) {
      if (!ids.add(location.locationId())) {
        throw new IllegalArgumentException("duplicate purge location");
      }
    }
  }

  public enum Kind {
    DATABASE,
    AGGREGATE,
    ARCHIVE,
    CACHE,
    DERIVED,
    RECOVERY
  }

  public record Location(
      String locationId, Kind kind, boolean shared, Set<String> remainingAuthorizedReferences) {
    public Location {
      requireSafeId(locationId);
      Objects.requireNonNull(kind, "kind");
      remainingAuthorizedReferences = Set.copyOf(remainingAuthorizedReferences);
      if (!shared && !remainingAuthorizedReferences.isEmpty()) {
        throw new IllegalArgumentException("non-shared location has remaining references");
      }
    }
  }

  static void requireSafeId(String id) {
    if (id == null || !SAFE_ID.matcher(id).matches()) {
      throw new IllegalArgumentException("invalid opaque purge location identifier");
    }
  }
}
