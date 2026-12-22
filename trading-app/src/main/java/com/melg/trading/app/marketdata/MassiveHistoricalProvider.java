package com.melg.trading.app.marketdata;

import static com.melg.trading.core.marketdata.AcquisitionException.Category.MD_BUDGET_DENIED;
import static com.melg.trading.core.marketdata.AcquisitionException.Category.MD_DEADLINE;
import static com.melg.trading.core.marketdata.AcquisitionException.Category.MD_METADATA_UNKNOWN;
import static com.melg.trading.core.marketdata.AcquisitionException.Category.MD_RESPONSE_INVALID;

import com.melg.trading.core.marketdata.AcquisitionException;
import com.melg.trading.core.marketdata.DataAccessDeniedException;
import com.melg.trading.core.marketdata.HistoricalMarketDataProvider;
import com.melg.trading.core.marketdata.RawPage;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** Adapter for Massive historical data with no production origin override. */
public final class MassiveHistoricalProvider implements HistoricalMarketDataProvider {
  private static final String PREFIX = "/futures/v1/";
  private static final String CONTRACTS_PATH = PREFIX + "contracts";
  private static final String PRODUCTS_PATH = PREFIX + "products";
  private static final String SCHEDULES_PATH = PREFIX + "schedules";
  private static final JsonMapper JSON =
      JsonMapper.builder().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();
  private static final Duration MAX_IO = Duration.ofSeconds(30);
  private static final int MAX_RESPONSE_BYTES = 64 * 1024 * 1024;
  private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
  private final URI origin;
  private final String apiKey;
  private final PacedRequests paced;
  private final Clock clock;
  private final HttpClient http;
  private final byte[] credential;
  private final Duration maxIo;

  public MassiveHistoricalProvider(String apiKey) {
    this(apiKey, Path.of("data", "acquisition", "budget"));
  }

  public MassiveHistoricalProvider(String apiKey, Path budgetDirectory) {
    this(apiKey, budgetDirectory, Clock.systemUTC());
  }

  MassiveHistoricalProvider(String apiKey, Path budgetDirectory, Clock clock) {
    this(
        "https://api.massive.com",
        apiKey,
        new PacedRequests(Objects.requireNonNull(budgetDirectory), clock, Thread::sleep));
  }

  MassiveHistoricalProvider(String baseUrl, String apiKey, PacedRequests paced) {
    this(baseUrl, apiKey, paced, MAX_IO);
  }

  MassiveHistoricalProvider(String baseUrl, String apiKey, PacedRequests paced, Duration maxIo) {
    this.origin = URI.create(baseUrl);
    this.apiKey = Objects.requireNonNull(apiKey);
    this.paced = paced;
    this.clock = paced.clock();
    this.credential = apiKey.getBytes(StandardCharsets.UTF_8);
    this.maxIo = Objects.requireNonNull(maxIo);
    http =
        HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(15))
            .build();
  }

  /**
   * Resolves historical contract metadata for the exact product/ticker as of the supplied instant.
   */
  public MassiveContract resolveContract(
      String productCode, String ticker, Instant asOf, Instant deadline) {
    return resolveContract(productCode, ticker, asOf, deadline, () -> {});
  }

  public MassiveContract resolveContract(
      String productCode, String ticker, Instant asOf, Instant deadline, Runnable beforeAttempt) {
    requireContractQuery(productCode, ticker, asOf, deadline);
    LocalDate asOfDate = asOf.atZone(NEW_YORK).toLocalDate();
    URI first =
        path(CONTRACTS_PATH.substring(PREFIX.length()))
            .queryParam("product_code", productCode)
            .queryParam("ticker", ticker)
            .queryParam("date", asOfDate)
            .queryParam("limit", 1000)
            .queryParam("sort", "ticker.asc")
            .build()
            .encode()
            .toUri();
    ArrayNode results = JSON.createArrayNode();
    String cursor = null;
    var seen = new HashSet<String>();
    do {
      URI uri =
          cursor == null ? first : MassiveContinuation.forRequest(cursor, origin, first, apiKey);
      RawPage raw =
          requestPage(
              uri,
              deadline,
              "contracts:" + productCode + ":" + ticker + (cursor == null ? "" : ":" + cursor),
              ticker,
              cursor != null,
              beforeAttempt);
      if (raw.status() != RawPage.Status.OK) throw invalid();
      Envelope envelope = parseEnvelope(raw.body(), CONTRACTS_PATH, 1000);
      for (JsonNode result : envelope.results()) results.add(result);
      cursor = envelope.nextUrl();
      if (cursor != null && !seen.add(cursor)) throw invalid();
    } while (cursor != null);
    return MassiveContractCodec.resolveResults(results, productCode, ticker, asOfDate);
  }

  MassiveContract resolveTpM1Contract(Instant asOf, Instant deadline, Runnable beforeAttempt) {
    var contract = resolveContract("MNQ", "MNQZ6", asOf, deadline, beforeAttempt);
    URI uri =
        path("products")
            .queryParam("product_code", "MNQ")
            .queryParam("date", contract.asOfDate())
            .build()
            .encode()
            .toUri();
    RawPage raw = requestPage(uri, deadline, "product-MNQ", null, false, beforeAttempt);
    if (raw.status() != RawPage.Status.OK) throw invalid();
    var product = parseEnvelope(raw.body(), PRODUCTS_PATH, 1000);
    if (product.nextUrl() != null) {
      throw new AcquisitionException(MD_METADATA_UNKNOWN, "Ambiguous paginated product metadata");
    }
    MassiveContractCodec.requireTpM1Facts(contract, product.results());
    return contract;
  }

  @Override
  public RawPage discover(DiscoveryQuery query) {
    return discover(query, () -> {});
  }

  @Override
  public RawPage discover(DiscoveryQuery query, Runnable beforeAttempt) {
    LocalDate asOfDate = query.asOf().atZone(NEW_YORK).toLocalDate();
    ArrayNode contracts = JSON.createArrayNode();
    for (String root : query.roots()) {
      URI first = contractUri(root, asOfDate);
      String cursor = null;
      var seen = new HashSet<String>();
      do {
        URI uri =
            cursor == null ? first : MassiveContinuation.forRequest(cursor, origin, first, apiKey);
        RawPage raw =
            requestPage(
                uri,
                query.deadline(),
                "contracts:" + root + (cursor == null ? "" : ":" + cursor),
                null,
                cursor != null,
                beforeAttempt);
        if (raw.status() != RawPage.Status.OK) throw invalid();
        Envelope envelope = parseEnvelope(raw.body(), CONTRACTS_PATH, 1000);
        for (JsonNode result : envelope.results()) {
          contracts.add(MassiveContractCodec.canonicalContract(root, result, asOfDate));
        }
        cursor = envelope.nextUrl();
        if (cursor != null && !seen.add(cursor)) throw invalid();
      } while (cursor != null);
    }
    ObjectNode body = JSON.createObjectNode();
    body.set("contracts", contracts);
    return new RawPage(
        RawPage.Status.OK, JSON.writeValueAsBytes(body), "contracts", null, null, null, null);
  }

  @Override
  public RawPage schedules(ScheduleQuery query) {
    return schedules(query, () -> {});
  }

  @Override
  public RawPage schedules(ScheduleQuery query, Runnable beforeAttempt) {
    var codec = new MassiveScheduleCodec();
    for (String root : query.roots()) {
      URI first = scheduleUri(root, query);
      String cursor = null;
      var seen = new HashSet<String>();
      do {
        URI uri =
            cursor == null ? first : MassiveContinuation.forRequest(cursor, origin, first, apiKey);
        RawPage raw =
            requestPage(
                uri,
                query.deadline(),
                "schedules:" + root + (cursor == null ? "" : ":" + cursor),
                null,
                cursor != null,
                beforeAttempt);
        if (raw.status() != RawPage.Status.OK) throw invalid();
        Envelope envelope = parseEnvelope(raw.body(), SCHEDULES_PATH, 1000);
        codec.add(root, envelope.results());
        cursor = envelope.nextUrl();
        if (cursor != null && !seen.add(cursor)) throw invalid();
      } while (cursor != null);
    }
    return new RawPage(
        RawPage.Status.OK, codec.canonicalBody(), "schedules", null, null, null, null);
  }

  @Override
  public RawPage fetch(MinuteQuery query) {
    return fetch(query, () -> {});
  }

  @Override
  public RawPage fetch(MinuteQuery query, Runnable beforeAttempt) {
    String ticker = query.ticker();
    if (!ticker.matches("[A-Za-z0-9._-]+") || ticker.equals(".") || ticker.equals(".."))
      throw invalid();
    String aggsPath = PREFIX + "aggs/" + ticker;
    URI first =
        path("aggs/" + ticker)
            .queryParam("resolution", "1min")
            .queryParam("window_start.gte", epochNanos(query.start()))
            .queryParam("window_start.lt", epochNanos(query.end()))
            .queryParam("sort", "window_start.asc")
            .queryParam("limit", 50_000)
            .build()
            .encode()
            .toUri();
    URI uri =
        query.cursor() == null
            ? first
            : MassiveContinuation.forRequest(query.cursor(), origin, first, apiKey);
    RawPage raw =
        requestPage(
            uri,
            query.deadline(),
            query.requestIdentity(),
            ticker,
            query.cursor() != null,
            beforeAttempt);
    if (raw.status() == RawPage.Status.CURSOR_EXPIRED) return raw;
    if (raw.status() != RawPage.Status.OK) throw invalid();
    Envelope envelope = parseEnvelope(raw.body(), aggsPath, 50_000);
    if (envelope.nextUrl() != null) {
      MassiveContinuation.forRequest(envelope.nextUrl(), origin, first, apiKey);
    }
    return new RawPage(
        RawPage.Status.OK,
        envelope.body(),
        query.requestIdentity(),
        ticker,
        query.start(),
        query.end(),
        envelope.nextUrl(),
        envelope.changed() ? RawPage.ArchiveFormat.REDACTED_JSON_V1 : RawPage.ArchiveFormat.EXACT,
        envelope.originalResponseDigest());
  }

  private URI scheduleUri(String root, ScheduleQuery query) {
    return path(SCHEDULES_PATH.substring(PREFIX.length()))
        .queryParam("product_code", root)
        .queryParam("session_end_date.gte", query.start().atZone(NEW_YORK).toLocalDate())
        .queryParam("session_end_date.lte", query.end().atZone(NEW_YORK).toLocalDate())
        .queryParam("limit", 1000)
        .queryParam("sort", "session_end_date.asc")
        .build()
        .encode()
        .toUri();
  }

  private URI contractUri(String root, LocalDate asOfDate) {
    return path(CONTRACTS_PATH.substring(PREFIX.length()))
        .queryParam("product_code", root)
        .queryParam("date", asOfDate)
        .queryParam("limit", 1000)
        .queryParam("sort", "ticker.asc")
        .build()
        .encode()
        .toUri();
  }

  private UriComponentsBuilder path(String path) {
    return UriComponentsBuilder.fromUri(origin).path(PREFIX + path);
  }

  private RawPage requestPage(
      URI uri,
      Instant deadline,
      String identity,
      String ticker,
      boolean continued,
      Runnable beforeAttempt) {
    var retryMillis = new long[] {-1};
    Supplier<RawPage> attempt =
        () -> {
          beforeAttempt.run();
          return exchange(uri, deadline, identity, ticker, continued, retryMillis);
        };
    try {
      return paced.execute(deadline, attempt);
    } catch (RetryableResponse retry) {
      paced.pause(deadline, retryMillis[0]);
      try {
        return paced.execute(deadline, attempt);
      } catch (RetryableResponse exhausted) {
        throw new AcquisitionException(MD_BUDGET_DENIED, "Provider retry exhausted");
      }
    }
  }

  private Envelope parseEnvelope(byte[] body, String expectedPath, int maxRows) {
    try {
      JsonNode node = JSON.readTree(body);
      MassiveContractCodec.results(node, maxRows);
      String nextUrl = null;
      String original = null;
      JsonNode nextNode = node.path("next_url");
      if (!nextNode.isMissingNode() && !nextNode.isNull()) {
        if (!nextNode.isString() || nextNode.asText().isBlank()) throw invalid();
        original = nextNode.asText();
        nextUrl = MassiveContinuation.validate(original, origin, expectedPath, apiKey).toString();
      }
      boolean changed = !Objects.equals(original, nextUrl);
      if (changed && node instanceof ObjectNode object) {
        if (nextUrl == null) object.remove("next_url");
        else object.put("next_url", nextUrl);
      }
      byte[] sanitized = changed ? JSON.writeValueAsBytes(node) : body;
      if (containsCredential(sanitized) || containsDecodedCredential(node)) throw invalid();
      String originalResponseDigest = changed ? sha256Hex(body) : null;
      return new Envelope(node, sanitized, nextUrl, changed, originalResponseDigest);
    } catch (JacksonException e) {
      throw invalid();
    }
  }

  private RawPage exchange(
      URI uri,
      Instant deadline,
      String identity,
      String ticker,
      boolean continued,
      long[] retryMillis) {
    Duration remaining = Duration.between(clock.instant(), deadline);
    if (remaining.isNegative() || remaining.isZero()) throw deadline();
    boolean deadlineLimited = remaining.compareTo(maxIo) <= 0;
    var factory = new JdkClientHttpRequestFactory(http);
    factory.setReadTimeout(deadlineLimited ? remaining : maxIo);
    try {
      return RestClient.builder()
          .requestFactory(factory)
          .build()
          .get()
          .uri(uri)
          .headers(headers -> headers.setBearerAuth(apiKey))
          .exchange((req, res) -> {
            int status = res.getStatusCode().value();
            String header = res.getHeaders().getFirst("Retry-After");
            if (status == 429 || status >= 500 && status < 600) {
              retryMillis[0] = retryMillis(header);
              throw new RetryableResponse();
            }
            if (status == 401 || status == 403) {
              throw new DataAccessDeniedException(DataAccessDeniedException.Reason.UNCOVERED_SCOPE);
            }
            if (continued && (status == 400 || status == 404 || status == 410)) {
              return new RawPage(
                  RawPage.Status.CURSOR_EXPIRED, new byte[0], identity, ticker, null, null, null);
            }
            if (status != 200) throw invalid();
            byte[] bytes = res.getBody().readNBytes(MAX_RESPONSE_BYTES + 1);
            if (bytes.length > MAX_RESPONSE_BYTES) throw invalid();
            return new RawPage(RawPage.Status.OK, bytes, identity, ticker, null, null, null);
          });
    } catch (RestClientException e) {
      for (Throwable cause = e; cause != null; cause = cause.getCause()) {
        if (cause instanceof HttpTimeoutException || cause instanceof TimeoutException) {
          if (deadlineLimited || !clock.instant().isBefore(deadline)) throw deadline();
          retryMillis[0] = retryMillis(null);
          throw new RetryableResponse();
        }
      }
      throw invalid();
    }
  }

  private boolean containsDecodedCredential(JsonNode node) {
    if (apiKey.isEmpty()) return false;
    if (node.isString()) return node.asText().contains(apiKey);
    if (node.isObject()) {
      for (var field : node.properties()) {
        if (field.getKey().contains(apiKey) || containsDecodedCredential(field.getValue()))
          return true;
      }
    } else if (node.isArray()) {
      for (JsonNode element : node) {
        if (containsDecodedCredential(element)) return true;
      }
    }
    return false;
  }

  private long retryMillis(String header) {
    if (header != null && header.matches("[0-9]+")) {
      try {
        return Math.multiplyExact(Long.parseLong(header), 1_000);
      } catch (NumberFormatException | ArithmeticException e) {
        return Long.MAX_VALUE;
      }
    }
    if (header != null) {
      try {
        Instant until =
            ZonedDateTime.parse(header, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
        return Math.max(0, Duration.between(clock.instant(), until).toMillis());
      } catch (DateTimeException ignored) {
        // An unrecognized delay header uses the same bounded backoff as an absent header.
      }
    }
    return ThreadLocalRandom.current().nextLong(1_000, 2_001);
  }

  private boolean containsCredential(byte[] bytes) {
    if (credential.length == 0) return false;
    outer:
    for (int i = 0; i <= bytes.length - credential.length; i++) {
      for (int j = 0; j < credential.length; j++) {
        if (bytes[i + j] != credential[j]) continue outer;
      }
      return true;
    }
    return false;
  }

  private static void requireContractQuery(
      String productCode, String ticker, Instant asOf, Instant deadline) {
    if (productCode == null
        || productCode.isBlank()
        || ticker == null
        || ticker.isBlank()
        || asOf == null
        || deadline == null) {
      throw new AcquisitionException(
          MD_METADATA_UNKNOWN, "Historical contract lookup requires product, ticker and as-of");
    }
  }

  private static String epochNanos(Instant instant) {
    try {
      return Long.toString(
          Math.addExact(
              Math.multiplyExact(instant.getEpochSecond(), 1_000_000_000L), instant.getNano()));
    } catch (ArithmeticException e) {
      throw invalid();
    }
  }

  private record Envelope(
      JsonNode node, byte[] body, String nextUrl, boolean changed, String originalResponseDigest) {
    JsonNode results() {
      return node.path("results");
    }
  }

  private static String sha256Hex(byte[] bytes) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    } catch (NoSuchAlgorithmException e) {
      throw new AssertionError(e);
    }
  }

  private static final class RetryableResponse extends RuntimeException {}

  private static AcquisitionException deadline() {
    return new AcquisitionException(MD_DEADLINE, "Provider request deadline reached");
  }

  private static AcquisitionException invalid() {
    return new AcquisitionException(
        MD_RESPONSE_INVALID, "Invalid provider response or continuation");
  }
}
