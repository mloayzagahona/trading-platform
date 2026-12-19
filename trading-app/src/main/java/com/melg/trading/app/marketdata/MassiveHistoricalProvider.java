package com.melg.trading.app.marketdata;

import static com.melg.trading.core.marketdata.AcquisitionException.Category.MD_BUDGET_DENIED;
import static com.melg.trading.core.marketdata.AcquisitionException.Category.MD_DEADLINE;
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
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeoutException;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Massive-compatible historical transport with no production origin override. */
public final class MassiveHistoricalProvider implements HistoricalMarketDataProvider {
  private static final String PREFIX = "/futures/v1/";
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final Duration MAX_IO = Duration.ofSeconds(30);
  private static final int MAX_RESPONSE_BYTES = 64 * 1024 * 1024;
  private final URI origin;
  private final String apiKey;
  private final PacedRequests paced;
  private final Clock clock;
  private final HttpClient http;
  private final byte[] credential;

  public MassiveHistoricalProvider(String apiKey) {
    this(apiKey, Path.of("data", "acquisition", "budget"));
  }

  public MassiveHistoricalProvider(String apiKey, Path budgetDirectory) {
    this(
        "https://api.massive.com",
        apiKey,
        new PacedRequests(
            Objects.requireNonNull(budgetDirectory), Clock.systemUTC(), Thread::sleep));
  }

  MassiveHistoricalProvider(String baseUrl, String apiKey, PacedRequests paced) {
    this.origin = URI.create(baseUrl);
    this.apiKey = Objects.requireNonNull(apiKey);
    this.paced = paced;
    this.clock = paced.clock();
    this.credential = apiKey.getBytes(StandardCharsets.UTF_8);
    http =
        HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(15))
            .build();
  }

  @Override
  public RawPage discover(DiscoveryQuery query) {
    return discover(query, () -> {});
  }

  @Override
  public RawPage discover(DiscoveryQuery query, Runnable beforeAttempt) {
    URI uri =
        path("contracts")
            .queryParam("roots", String.join(",", query.roots()))
            .queryParam("asOf", query.asOf())
            .build()
            .encode()
            .toUri();
    return request(uri, query.deadline(), "contracts", null, false, beforeAttempt);
  }

  @Override
  public RawPage schedules(ScheduleQuery query) {
    return schedules(query, () -> {});
  }

  @Override
  public RawPage schedules(ScheduleQuery query, Runnable beforeAttempt) {
    URI uri =
        path("schedules")
            .queryParam("products", String.join(",", query.roots()))
            .queryParam("start", query.start())
            .queryParam("end", query.end())
            .build()
            .encode()
            .toUri();
    return request(uri, query.deadline(), "schedules", null, false, beforeAttempt);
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
    URI uri =
        query.cursor() == null
            ? path("aggs/" + ticker)
                .queryParam("start", query.start())
                .queryParam("end", query.end())
                .queryParam("resolution", "1m")
                .queryParam("sort", "asc")
                .queryParam("limit", 50_000)
                .build()
                .encode()
                .toUri()
            : continuation(query.cursor(), ticker);
    return request(
        uri,
        query.deadline(),
        query.requestIdentity(),
        ticker,
        query.cursor() != null,
        beforeAttempt);
  }

  private UriComponentsBuilder path(String path) {
    return UriComponentsBuilder.fromUri(origin).path(PREFIX + path);
  }

  private RawPage request(
      URI uri,
      Instant deadline,
      String identity,
      String ticker,
      boolean continued,
      Runnable beforeAttempt) {
    var retryMillis = new long[] {-1};
    java.util.function.Supplier<RawPage> attempt =
        () -> {
          beforeAttempt.run();
          return exchange(uri, deadline, identity, ticker, continued, retryMillis);
        };
    RawPage raw;
    try {
      raw = paced.execute(deadline, attempt);
    } catch (RetryableResponse retry) {
      paced.pause(deadline, retryMillis[0]);
      try {
        raw = paced.execute(deadline, attempt);
      } catch (RetryableResponse exhausted) {
        throw new AcquisitionException(MD_BUDGET_DENIED, "Provider retry exhausted");
      }
    }
    if (raw.status() == RawPage.Status.CURSOR_EXPIRED) return raw;
    if (raw.status() != RawPage.Status.OK) throw invalid();
    byte[] body = raw.body();
    try {
      JsonNode envelope = JSON.readTree(body);
      if (!envelope.isObject() || envelope.has("error")) throw invalid();
      if (ticker == null) {
        if (!envelope.path(identity.equals("contracts") ? "contracts" : "products").isArray())
          throw invalid();
        return raw;
      }
      var rows = envelope.path("rows");
      if (!ticker.equals(envelope.path("ticker").asText(""))
          || !rows.isArray()
          || rows.size() > 50_000) throw invalid();
      var cursor = envelope.path("cursor");
      if (!cursor.isNull() && !cursor.isString()) throw invalid();
      String next = cursor.isNull() ? null : continuation(cursor.asText(), ticker).toString();
      Instant start = Instant.parse(envelope.path("start").asText(""));
      Instant end = Instant.parse(envelope.path("end").asText(""));
      if (!start.isBefore(end)) throw invalid();
      return new RawPage(RawPage.Status.OK, body, identity, ticker, start, end, next);
    } catch (JacksonException | DateTimeException e) {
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
    boolean deadlineLimited = remaining.compareTo(MAX_IO) <= 0;
    var factory = new JdkClientHttpRequestFactory(http);
    factory.setReadTimeout(deadlineLimited ? remaining : MAX_IO);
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
            if (bytes.length > MAX_RESPONSE_BYTES || containsCredential(bytes)) throw invalid();
            return new RawPage(RawPage.Status.OK, bytes, identity, null, null, null, null);
          });
    } catch (RestClientException e) {
      if (deadlineLimited) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
          if (cause instanceof HttpTimeoutException || cause instanceof TimeoutException)
            throw deadline();
        }
      }
      throw invalid();
    }
  }

  private URI continuation(String value, String ticker) {
    try {
      URI uri = URI.create(value);
      String path = uri.getRawPath();
      if (!origin.getScheme().equals(uri.getScheme())
          || !origin.getHost().equals(uri.getHost())
          || origin.getPort() != uri.getPort()
          || uri.getRawUserInfo() != null
          || uri.getRawFragment() != null
          || path == null
          || !path.equals(PREFIX + "aggs/" + ticker)
          || path.contains("%")
          || !path.equals(uri.normalize().getRawPath())
          || hasCredentialQuery(uri)
          || (!apiKey.isEmpty()
              && (value.contains(apiKey)
                  || (uri.getQuery() != null && uri.getQuery().contains(apiKey))))) throw invalid();
      return uri;
    } catch (IllegalArgumentException e) {
      throw invalid();
    }
  }

  private static boolean hasCredentialQuery(URI uri) {
    String query = uri.getQuery();
    return query != null
        && java.util.regex.Pattern.compile(
                "(?:^|[&;])(?:api[_-]?key|authorization|access[_-]?token|token)(?:=|[&;]|$)",
                java.util.regex.Pattern.CASE_INSENSITIVE)
            .matcher(query)
            .find();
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

  private static final class RetryableResponse extends RuntimeException {}

  private static AcquisitionException deadline() {
    return new AcquisitionException(MD_DEADLINE, "Provider request deadline reached");
  }

  private static AcquisitionException invalid() {
    return new AcquisitionException(
        MD_RESPONSE_INVALID, "Invalid provider response or continuation");
  }
}
