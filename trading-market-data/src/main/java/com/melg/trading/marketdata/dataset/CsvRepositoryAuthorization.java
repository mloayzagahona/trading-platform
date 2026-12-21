package com.melg.trading.marketdata.dataset;

import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.RevocationGate;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.marketdata.dataset.CanonicalCsvSnapshotRepository.Inputs;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;

final class CsvRepositoryAuthorization {
  private final Consumer<String> profile;
  private final Function<DatasetId, Inputs> dataset;
  private final RevocationGate revocations;

  CsvRepositoryAuthorization(
      Consumer<String> profile, Function<DatasetId, Inputs> dataset, RevocationGate revocations) {
    this.profile = Objects.requireNonNull(profile, "authorizeProfile");
    this.dataset = Objects.requireNonNull(dataset, "authorizeDataset");
    this.revocations = revocations;
  }

  void authorizeProfile(String profileId) {
    try {
      profile.accept(profileId);
    } catch (RuntimeException exception) {
      throw new SnapshotException("DATA_ACCESS_DENIED", "REPLAY profile authorization denied");
    }
  }

  Inputs authorize(DatasetId id) {
    if (id == null) {
      throw new SnapshotException("DATA_ACCESS_DENIED", "REPLAY dataset authorization denied");
    }
    revocations.requireReadable(id);
    Inputs inputs;
    try {
      inputs = dataset.apply(id);
    } catch (RuntimeException exception) {
      throw new SnapshotException("DATA_ACCESS_DENIED", "REPLAY dataset authorization denied");
    }
    if (inputs == null) {
      throw new SnapshotException("DATA_ACCESS_DENIED", "REPLAY dataset authorization denied");
    }
    revocations.requireReadable(id);
    return inputs;
  }
}
