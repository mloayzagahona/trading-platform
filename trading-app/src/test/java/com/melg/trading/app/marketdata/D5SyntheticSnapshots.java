package com.melg.trading.app.marketdata;

import com.melg.trading.app.DatabaseReadiness;
import com.melg.trading.backtesting.PinnedSnapshotReplay;
import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.AccessScope.Operation;
import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.AcquisitionPlan;
import com.melg.trading.core.marketdata.AcquisitionPlan.ContractCandidate;
import com.melg.trading.core.marketdata.CalendarDefinition;
import com.melg.trading.core.marketdata.CalendarDefinition.Day;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.HistoricalMarketDataProvider.MinuteQuery;
import com.melg.trading.core.marketdata.MarketDataMetadata;
import com.melg.trading.core.marketdata.MarketDataPageProvider;
import com.melg.trading.core.marketdata.MinuteBar;
import com.melg.trading.core.marketdata.PublicationEvidence;
import com.melg.trading.core.marketdata.PublicationEvidence.Rights;
import com.melg.trading.core.marketdata.RawPage;
import com.melg.trading.core.marketdata.RollPolicy;
import com.melg.trading.core.marketdata.RollPolicy.Candidate;
import com.melg.trading.core.marketdata.RollPolicy.CutoffKind;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.SnapshotRepository;
import com.melg.trading.core.marketdata.StagedDataset;
import com.melg.trading.marketdata.acquisition.AcquisitionCheckpoint;
import com.melg.trading.marketdata.acquisition.AcquisitionLifecycle;
import com.melg.trading.marketdata.acquisition.AcquisitionRunner;
import com.melg.trading.marketdata.acquisition.CollectionOutcome;
import com.melg.trading.marketdata.acquisition.D4LineageVerifier;
import com.melg.trading.marketdata.acquisition.RawPageArchive;
import com.melg.trading.marketdata.dataset.CanonicalCsvSnapshotRepository;
import com.melg.trading.marketdata.dataset.CanonicalM1;
import com.melg.trading.marketdata.governance.EntitlementGate;
import com.melg.trading.marketdata.governance.InputOriginVerifier.Origin;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import tools.jackson.databind.json.JsonMapper;

/** Real D4 publication plus the matching explicit CSV generation for D5 parity tests. */
final class D5SyntheticSnapshots {
  static final String PROFILE = "d5-profile";
  static final String ROOT_ES = "ES";
  static final String ROOT_NQ = "NQ";
  static final String ES_U = "ESU6";
  static final String ES_Z = "ESZ6";
  static final String NQ_Z = "NQZ6";
  static final String SOURCE = "synthetic-source";
  static final String ACCOUNT = "synthetic-account";
  static final String RIGHTS_REFERENCE = "synthetic-rights-reference";
  static final String POLICY_DIGEST = "c".repeat(64);
  static final Instant SESSION_START = Instant.parse("2026-12-13T23:00:00Z");
  static final Instant START = Instant.parse("2026-12-14T02:55:00Z");
  static final Instant ROLL_TIME = Instant.parse("2026-12-14T03:00:00Z");
  static final Instant EMPTY_START = Instant.parse("2026-12-14T03:00:00Z");
  static final Instant EMPTY_END = Instant.parse("2026-12-14T03:05:00Z");
  static final Instant END = Instant.parse("2026-12-14T03:10:00Z");
  static final Instant T_EXPECTED_H4 = Instant.parse("2026-12-14T03:00:00Z");
  static final Instant NOW = Instant.parse("2026-12-14T04:00:00Z");
  private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
  private static final JsonMapper JSON = JsonMapper.builder().build();

  private final D4DatabaseFixture database;
  private final Path csvRoot;
  private final String profile;
  private final DatasetId csvId;
  private final DatasetId dbId;
  private final MarketDataMetadata metadata;
  private final List<MinuteBar> rows;
  private final List<CalendarDefinition> calendars;
  private final RollPolicy policy;
  private final Rights rights;
  private final PlannedRange coverage;
  private final Instant closedThrough;
  private final String dbContentDigest;
  private final String csvManifestDigest;

  private D5SyntheticSnapshots(
      D4DatabaseFixture database,
      Path csvRoot,
      String profile,
      DatasetId csvId,
      DatasetId dbId,
      MarketDataMetadata metadata,
      List<MinuteBar> rows,
      List<CalendarDefinition> calendars,
      RollPolicy policy,
      Rights rights,
      PlannedRange coverage,
      Instant closedThrough,
      String dbContentDigest,
      String csvManifestDigest) {
    this.database = database;
    this.csvRoot = csvRoot;
    this.profile = profile;
    this.csvId = csvId;
    this.dbId = dbId;
    this.metadata = metadata;
    this.rows = List.copyOf(rows);
    this.calendars = List.copyOf(calendars);
    this.policy = policy;
    this.rights = rights;
    this.coverage = coverage;
    this.closedThrough = closedThrough;
    this.dbContentDigest = dbContentDigest;
    this.csvManifestDigest = csvManifestDigest;
  }

  static D5SyntheticSnapshots create(D4DatabaseFixture database, Path csvRoot, String profile)
      throws Exception {
    return create(database, csvRoot, profile, END);
  }

  static D5SyntheticSnapshots create(
      D4DatabaseFixture database, Path csvRoot, String profile, Instant coverageEnd)
      throws Exception {
    DatasetId dbId = new DatasetId(UUID.randomUUID().toString());
    DatasetId csvId = new DatasetId("csv-" + UUID.randomUUID());
    Path acquisitionRoot = csvRoot.resolve("acquisitions").resolve(dbId.value());
    Files.createDirectories(acquisitionRoot);
    Files.write(
        acquisitionRoot.resolve("no-trade-evidence.json"),
        JSON.writeValueAsBytes(noTradeEvidence(coverageEnd)));
    PlannedRange coverage = new PlannedRange(SESSION_START, coverageEnd);
    List<CalendarDefinition> calendars = buildCalendars();
    List<ContractCandidate> candidates =
        List.of(candidate(ROOT_ES, ES_U), candidate(ROOT_ES, ES_Z), candidate(ROOT_NQ, NQ_Z));
    AcquisitionPlan plan =
        new AcquisitionPlan(
            "plan-" + dbId.value(),
            NOW,
            SESSION_START,
            coverageEnd,
            Duration.ZERO,
            coverage,
            coverage,
            candidates,
            "2026.12",
            "a".repeat(64),
            10,
            "fingerprint-d5",
            SOURCE,
            ACCOUNT,
            List.of(coverage),
            5);
    AcquisitionRunner runner =
        new AcquisitionRunner(
            (scope, at) -> {},
            new SyntheticProvider(coverageEnd),
            new RawPageArchive(acquisitionRoot),
            new AcquisitionCheckpoint(acquisitionRoot),
            frozen ->
                new TimescaleM1Stager(
                    frozen,
                    database.writerSource(),
                    syntheticGate(),
                    new DatabaseReadiness(database.writerSource(), D4DatabaseFixture.WRITER)),
            acquisitionRoot,
            NOW.plusSeconds(3600),
            Clock.fixed(NOW, ZoneOffset.UTC));
    CollectionOutcome outcome = runner.collect(plan, dbId);
    if (outcome.state() != AcquisitionLifecycle.STAGED) {
      throw new IllegalStateException("staging failed: " + outcome);
    }
    StagedDataset staged = outcome.staging().staged();
    MarketDataMetadata metadata;
    List<MinuteBar> rows;
    try (Connection connection = database.writerSource().getConnection()) {
      ControlledM1StageSql m1Sql = new ControlledM1StageSql();
      ControlledM1StageSql.Evidence evidence = m1Sql.evidence(connection, dbId.value());
      metadata = AggregatePayloads.metadataFromFrozen(evidence.metadataFrozenMetadata());
      rows = m1Sql.rows(connection, dbId.value());
    }
    RollPolicy policy = buildPolicy();
    String parity =
        new TimescaleAggregatePreparation(
                database.writerSource(),
                new DatabaseReadiness(database.writerSource(), D4DatabaseFixture.WRITER),
                datasetAccess(dbId.value()))
            .prepare(staged, calendars, Map.of(), coverageEnd);
    String rollDigest =
        new TimescaleRollPreparation(
                database.writerSource(),
                new DatabaseReadiness(database.writerSource(), D4DatabaseFixture.WRITER),
                datasetAccess(dbId.value()))
            .prepare(staged, policy);
    String mappingDigest =
        singleString(
            database,
            "SELECT mapping_digest FROM market_data.aggregate_attestation WHERE dataset_id = '"
                + dbId.value()
                + "'");
    String eligibilityDigest =
        singleString(
            database,
            "SELECT projection_digest FROM market_data.roll_attestation WHERE dataset_id = '"
                + dbId.value()
                + "'");
    String calendarIdentity = calendarIdentity(calendars);
    Rights rights = buildRights();
    PublicationEvidence evidence =
        new PublicationEvidence(
            RIGHTS_REFERENCE,
            new D4LineageVerifier(acquisitionRoot).verify(plan, staged),
            plan.scheduleVersion(),
            plan.scheduleHash(),
            PublicationPayloads.calendarDigest(calendarIdentity),
            mappingDigest,
            parity,
            POLICY_DIGEST,
            rollDigest,
            eligibilityDigest);
    String contentDigest =
        PublicationPayloads.contentDigest(profile, staged, evidence, rights, calendarIdentity);
    Map<DatasetId, AcquisitionPlan> plans = Map.of(dbId, plan);
    TimescaleSnapshotPublisher publisher =
        new TimescaleSnapshotPublisher(
            database.writerSource(),
            new DatabaseReadiness(database.writerSource(), D4DatabaseFixture.WRITER),
            new SnapshotAccess(
                id ->
                    new AccessScope(Operation.STORE, id.value(), SOURCE, ACCOUNT, id.value(), null),
                syntheticGate(),
                Clock.fixed(NOW, ZoneOffset.UTC)),
            plans::get,
            new D4LineageVerifier(acquisitionRoot),
            reference ->
                reference.equals(RIGHTS_REFERENCE) ? Optional.of(rights) : Optional.empty(),
            Clock.fixed(NOW, ZoneOffset.UTC));
    if (!dbId.equals(publisher.publish(profile, staged, evidence))) {
      throw new IllegalStateException("publication failed");
    }
    String csvManifestDigest =
        writeCsvGeneration(
            csvRoot,
            profile,
            csvId,
            dbId,
            metadata,
            rows,
            calendars,
            policy,
            rights,
            contentDigest,
            coverageEnd,
            true);
    return new D5SyntheticSnapshots(
        database,
        csvRoot,
        profile,
        csvId,
        dbId,
        metadata,
        rows,
        calendars,
        policy,
        rights,
        coverage,
        coverageEnd,
        contentDigest,
        csvManifestDigest);
  }

  DatasetId addCsvTarget(List<MinuteBar> variantRows) throws Exception {
    DatasetId variant = new DatasetId("csv-" + UUID.randomUUID());
    writeCsvGeneration(
        csvRoot,
        profile,
        variant,
        dbId,
        metadata,
        variantRows,
        calendars,
        policy,
        rights,
        dbContentDigest,
        closedThrough,
        false);
    return variant;
  }

  CanonicalCsvSnapshotRepository csvAdapter() {
    SnapshotAccess access =
        new SnapshotAccess(
            id ->
                id.equals(csvId)
                    ? new AccessScope(
                        Operation.REPLAY, id.value(), SOURCE, ACCOUNT, id.value(), null)
                    : null,
            profileId ->
                profileId.equals(profile)
                    ? new AccessScope(Operation.REPLAY, profile, SOURCE, ACCOUNT, null, coverage)
                    : null,
            syntheticGate(),
            Clock.fixed(NOW, ZoneOffset.UTC));
    CanonicalCsvSnapshotRepository.Inputs inputs =
        new CanonicalCsvSnapshotRepository.Inputs(
            profile, metadata, calendars, policy, closedThrough, coverage, rights);
    return new CanonicalCsvSnapshotRepository(
        csvRoot,
        access::requireProfile,
        id -> {
          access.requireDataset(Operation.REPLAY, id);
          if (!id.equals(csvId)) {
            throw new SnapshotException("DATA_ACCESS_DENIED", "CSV dataset is not authorized");
          }
          return inputs;
        });
  }

  SnapshotRepository csvRepository() {
    return csvAdapter();
  }

  CanonicalCsvSnapshotRepository.Inputs inputs() {
    return new CanonicalCsvSnapshotRepository.Inputs(
        profile, metadata, calendars, policy, closedThrough, coverage, rights);
  }

  SnapshotRepository dbRepository() {
    SnapshotAccess access =
        new SnapshotAccess(
            id ->
                id.equals(dbId)
                    ? new AccessScope(
                        Operation.REPLAY, id.value(), SOURCE, ACCOUNT, id.value(), null)
                    : null,
            profileId ->
                profileId.equals(profile)
                    ? new AccessScope(Operation.REPLAY, profile, SOURCE, ACCOUNT, null, coverage)
                    : null,
            syntheticGate(),
            Clock.fixed(NOW, ZoneOffset.UTC));
    return new TimescaleSnapshotRepository(database.readerSource(), access);
  }

  ResearchReplayRunner runner() {
    Map<ResearchReplayRunner.Store, Supplier<SnapshotRepository>> stores =
        Map.of(
            ResearchReplayRunner.Store.CSV, this::csvRepository,
            ResearchReplayRunner.Store.TIMESCALEDB, this::dbRepository);
    return new ResearchReplayRunner(
        stores,
        (store, id) ->
            (store == ResearchReplayRunner.Store.CSV ? id.equals(csvId) : id.equals(dbId))
                ? coverage
                : null,
        new PinnedSnapshotReplay());
  }

  String profile() {
    return profile;
  }

  DatasetId csvId() {
    return csvId;
  }

  DatasetId dbId() {
    return dbId;
  }

  PlannedRange coverage() {
    return coverage;
  }

  Instant closedThrough() {
    return closedThrough;
  }

  String dbContentDigest() {
    return dbContentDigest;
  }

  String csvManifestDigest() {
    return csvManifestDigest;
  }

  Path csvRoot() {
    return csvRoot;
  }

  MarketDataMetadata metadata() {
    return metadata;
  }

  List<MinuteBar> rows() {
    return rows;
  }

  List<CalendarDefinition> calendars() {
    return calendars;
  }

  RollPolicy policy() {
    return policy;
  }

  Rights rights() {
    return rights;
  }

  D4DatabaseFixture database() {
    return database;
  }

  private static ContractCandidate candidate(String root, String contract) {
    return new ContractCandidate(
        root,
        "CME",
        contract,
        contract,
        LocalDate.parse("2027-03-19"),
        new BigDecimal("0.25"),
        List.of(LocalDate.parse("2026-12-13"), LocalDate.parse("2026-12-14")));
  }

  private static List<CalendarDefinition> buildCalendars() {
    List<Day> days =
        List.of(
            new Day(
                LocalDate.parse("2026-12-13"),
                List.of(new PlannedRange(SESSION_START, ROLL_TIME)),
                List.of()),
            new Day(
                LocalDate.parse("2026-12-14"),
                List.of(new PlannedRange(ROLL_TIME, END)),
                List.of()),
            new Day(
                LocalDate.parse("2026-12-15"),
                List.of(new PlannedRange(END, END.plusSeconds(300))),
                List.of()));
    List<CalendarDefinition> calendars = new ArrayList<>();
    for (String root : List.of(ROOT_ES, ROOT_NQ)) {
      String digest = CalendarDefinition.computeDigest(root, "2026.12", NEW_YORK, days);
      calendars.add(new CalendarDefinition(root, "2026.12", digest, NEW_YORK, days));
    }
    return calendars;
  }

  private static RollPolicy buildPolicy() {
    PlannedRange listing = new PlannedRange(START.minusSeconds(86400), END.plusSeconds(86400));
    Instant cutoff = Instant.parse("2026-12-20T00:00:00Z");
    List<Candidate> candidates =
        List.of(ROOT_ES, ROOT_NQ).stream()
            .map(root ->
                root.equals(ROOT_ES)
                    ? List.of(
                        new Candidate(
                            root,
                            ES_U,
                            LocalDate.parse("2026-12-19"),
                            listing,
                            cutoff,
                            "approved-cutoff",
                            CutoffKind.OTHER_APPROVED),
                        new Candidate(
                            root,
                            ES_Z,
                            LocalDate.parse("2027-03-19"),
                            listing,
                            cutoff,
                            "approved-cutoff",
                            CutoffKind.OTHER_APPROVED))
                    : List.of(
                        new Candidate(
                            root,
                            NQ_Z,
                            LocalDate.parse("2027-03-19"),
                            listing,
                            cutoff,
                            "approved-cutoff",
                            CutoffKind.OTHER_APPROVED)))
            .flatMap(List::stream)
            .toList();
    return new RollPolicy("roll-v1", POLICY_DIGEST, 1, candidates);
  }

  private static Rights buildRights() {
    return new Rights(
        RIGHTS_REFERENCE,
        SOURCE,
        ACCOUNT,
        Instant.parse("2026-12-01T00:00:00Z"),
        Instant.parse("2027-12-31T00:00:00Z"));
  }

  private static EntitlementGate syntheticGate() {
    return new EntitlementGate(scope -> Origin.SYNTHETIC, (scope, now) -> Optional.empty());
  }

  private static SnapshotAccess datasetAccess(String datasetId) {
    return new SnapshotAccess(
        id -> new AccessScope(Operation.STORE, id.value(), SOURCE, ACCOUNT, datasetId, null),
        syntheticGate(),
        Clock.fixed(NOW, ZoneOffset.UTC));
  }

  private static String calendarIdentity(List<CalendarDefinition> calendars) {
    return calendars.stream()
        .sorted(Comparator.comparing(CalendarDefinition::root))
        .map(calendar ->
            calendar.root()
                + "|"
                + calendar.version()
                + "|"
                + calendar.digest()
                + "|"
                + calendar.zone().getId())
        .collect(Collectors.joining("\n"));
  }

  private static String singleString(D4DatabaseFixture database, String sql) throws SQLException {
    try (Connection connection = database.migratorSource().getConnection();
        Statement statement = connection.createStatement();
        var rows = statement.executeQuery(sql)) {
      if (!rows.next()) {
        throw new IllegalStateException("expected row");
      }
      return rows.getString(1);
    }
  }

  private static String writeCsvGeneration(
      Path root,
      String profile,
      DatasetId csvId,
      DatasetId dbId,
      MarketDataMetadata metadata,
      List<MinuteBar> rows,
      List<CalendarDefinition> calendars,
      RollPolicy policy,
      Rights rights,
      String dbContentDigest,
      Instant coverageEnd,
      boolean writePointer)
      throws Exception {
    Path generation = root.resolve("snapshots").resolve(csvId.value());
    Path m1 = generation.resolve("m1");
    String logical = CanonicalM1.write(m1, rows.stream(), metadata);
    byte[] canonicalManifest = Files.readAllBytes(m1.resolve("manifest.json"));
    Map<String, String> calendarDigests = new LinkedHashMap<>();
    calendars.forEach(calendar -> calendarDigests.put(calendar.root(), calendar.digest()));
    Map<String, Object> manifest = new LinkedHashMap<>();
    manifest.put("schemaVersion", 1);
    manifest.put("profileId", profile);
    manifest.put("datasetId", csvId.value());
    manifest.put("canonicalManifestDigest", sha256Hex(canonicalManifest));
    manifest.put("m1LogicalDigest", logical);
    manifest.put("metadataDigest", CanonicalM1.metadataDigest(metadata));
    manifest.put("calendars", calendarDigests);
    manifest.put("policyDigest", policy.digest());
    manifest.put("rightsReference", rights.reference());
    manifest.put("coverageStart", SESSION_START.toString());
    manifest.put("coverageEnd", coverageEnd.toString());
    manifest.put("closedThrough", coverageEnd.toString());
    Map<String, Object> database = new LinkedHashMap<>();
    database.put("datasetId", dbId.value());
    database.put("contentDigest", dbContentDigest);
    manifest.put("database", database);
    byte[] manifestBytes = JSON.writeValueAsBytes(manifest);
    Files.write(generation.resolve("snapshot.json"), manifestBytes);
    String manifestDigest = sha256Hex(manifestBytes);
    if (writePointer) {
      Map<String, Object> pointer = new LinkedHashMap<>();
      pointer.put("schemaVersion", 1);
      pointer.put("datasetId", csvId.value());
      pointer.put("manifestDigest", manifestDigest);
      Path pointerPath = root.resolve("profiles").resolve(profile).resolve("current.json");
      Files.createDirectories(pointerPath.getParent());
      Files.write(pointerPath, JSON.writeValueAsBytes(pointer));
    }
    return manifestDigest;
  }

  private static String sha256Hex(byte[] bytes) throws Exception {
    return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
  }

  private static List<Map<String, String>> noTradeEvidence(Instant coverageEnd) {
    List<Map<String, String>> entries = new ArrayList<>();
    for (String contract : List.of(ES_U, ES_Z, NQ_Z)) {
      for (Instant minute = SESSION_START;
          minute.isBefore(coverageEnd);
          minute = minute.plusSeconds(60)) {
        if (!observed(minute, coverageEnd)) {
          Map<String, String> entry = new LinkedHashMap<>();
          entry.put("contractId", contract);
          entry.put("start", minute.toString());
          entry.put("end", minute.plusSeconds(60).toString());
          entry.put("reason", "synthetic no trade");
          entries.add(entry);
        }
      }
    }
    return entries;
  }

  private static boolean observed(Instant minute, Instant coverageEnd) {
    return (!minute.isBefore(START) && minute.isBefore(ROLL_TIME))
        || (!minute.isBefore(EMPTY_END) && minute.isBefore(coverageEnd));
  }

  private static final class SyntheticProvider implements MarketDataPageProvider {
    private final Instant coverageEnd;

    private SyntheticProvider(Instant coverageEnd) {
      this.coverageEnd = coverageEnd;
    }

    @Override
    public RawPage fetch(MinuteQuery query) {
      List<String> rows = new ArrayList<>();
      Instant minute = query.start();
      while (minute.isBefore(query.end())) {
        if (observed(minute, coverageEnd)) {
          rows.add(row(query.contractId(), minute));
        }
        minute = minute.plusSeconds(60);
      }
      String body =
          """
          {"ticker":"%s","start":"%s","end":"%s","cursor":null,"rows":[%s]}
          """
              .formatted(query.ticker(), query.start(), query.end(), String.join(",", rows));
      return new RawPage(
          RawPage.Status.OK,
          body.getBytes(StandardCharsets.UTF_8),
          query.requestIdentity(),
          query.ticker(),
          query.start(),
          query.end(),
          null);
    }

    private static String row(String contract, Instant minute) {
      long tick = Math.floorMod(minute.getEpochSecond() / 60, 17);
      BigDecimal price =
          new BigDecimal(contract.startsWith("NQ") ? "25000" : "20000")
              .add(BigDecimal.valueOf(tick))
              .add(new BigDecimal("0.25"));
      BigDecimal high = price.add(new BigDecimal("0.75"));
      BigDecimal low = price.subtract(new BigDecimal("0.75"));
      long volume =
          contract.equals(ES_Z)
              ? minute.isBefore(ROLL_TIME) ? 1 : 20
              : contract.equals(ES_U) ? minute.isBefore(ROLL_TIME) ? 10 : 1 : 5;
      return """
      {"t":%d,"o":"%s","h":"%s","l":"%s","c":"%s","v":%d,"dv":null,"n":null,"bc":1}
      """
          .formatted(
              minute.getEpochSecond() * 1_000_000_000L,
              price.toPlainString(),
              high.toPlainString(),
              low.toPlainString(),
              price.toPlainString(),
              volume);
    }
  }
}
