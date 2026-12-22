package com.melg.trading.app.marketdata;

import static com.melg.trading.core.marketdata.AcquisitionException.Category.MD_RESPONSE_INVALID;

import com.melg.trading.core.marketdata.AcquisitionException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Validates opaque vendor continuation URLs and removes credential query parameters. */
final class MassiveContinuation {
  private static final Set<String> SECRET_PARAMS =
      Set.of("apikey", "api_key", "api-key", "key", "token", "access_token", "authorization");
  private static final Set<String> ALLOWED_PARAMS =
      Set.of(
          "cursor",
          "window_start.gte",
          "window_start.lt",
          "sort",
          "limit",
          "resolution",
          "ticker",
          "product_code",
          "date",
          "active",
          "type",
          "session_end_date.gte",
          "session_end_date.lte");

  private MassiveContinuation() {}

  static URI forRequest(String value, URI origin, URI first, String apiKey) {
    URI continuation = validate(value, origin, first.getRawPath(), apiKey);
    var expected = expectedParameters(first);
    for (String part : continuation.getRawQuery().split("&", -1)) {
      int separator = part.indexOf('=');
      String name = part.substring(0, separator).toLowerCase(Locale.ROOT);
      if (!name.equals("cursor")
          && !decode(part.substring(separator + 1)).equals(expected.get(name))) {
        throw invalid();
      }
    }
    return continuation;
  }

  private static Map<String, String> expectedParameters(URI first) {
    var expected = new HashMap<String, String>();
    String query = first.getRawQuery();
    if (query == null || query.isEmpty()) return expected;
    for (String part : query.split("&", -1)) {
      int separator = part.indexOf('=');
      if (part.isEmpty() || separator < 0) throw invalid();
      String name = part.substring(0, separator).toLowerCase(Locale.ROOT);
      if (expected.put(name, decode(part.substring(separator + 1))) != null) throw invalid();
    }
    return expected;
  }

  private static String decode(String value) {
    try {
      return URLDecoder.decode(value, StandardCharsets.UTF_8);
    } catch (IllegalArgumentException e) {
      throw invalid();
    }
  }

  /** Resolves an implicit default port to the scheme's well-known port for comparison. */
  private static int normalizedPort(URI uri) {
    int port = uri.getPort();
    if (port != -1) {
      return port;
    }
    return "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
  }

  static URI validate(String value, URI origin, String expectedPath, String apiKey) {
    if (value == null) throw invalid();
    try {
      URI uri = URI.create(value);
      String path = uri.getRawPath();
      if (!origin.getScheme().equalsIgnoreCase(uri.getScheme())
          || origin.getHost() == null
          || uri.getHost() == null
          || !origin.getHost().equalsIgnoreCase(uri.getHost())
          || normalizedPort(origin) != normalizedPort(uri)
          || uri.getRawUserInfo() != null
          || uri.getRawFragment() != null
          || path == null
          || !path.equals(expectedPath)
          || path.contains("%")
          || !path.equals(uri.normalize().getRawPath())) {
        throw invalid();
      }
      String query = sanitizeQuery(uri.getRawQuery(), apiKey);
      String sanitizedValue =
          uri.getScheme()
              + "://"
              + uri.getRawAuthority()
              + path
              + (query == null ? "" : "?" + query);
      URI sanitized = new URI(sanitizedValue);
      if (!apiKey.isEmpty() && sanitized.toString().contains(apiKey)) throw invalid();
      return sanitized;
    } catch (IllegalArgumentException | URISyntaxException e) {
      throw invalid();
    }
  }

  private static String sanitizeQuery(String rawQuery, String apiKey) {
    if (rawQuery == null || rawQuery.isEmpty()) throw invalid();
    List<String> kept = new ArrayList<>();
    var names = new java.util.HashSet<String>();
    for (String part : rawQuery.split("&", -1)) {
      if (part.isEmpty()) throw invalid();
      int separator = part.indexOf('=');
      String rawName = separator < 0 ? part : part.substring(0, separator);
      String name = rawName.toLowerCase(Locale.ROOT);
      if (separator < 0 || !names.add(name)) throw invalid();
      String decodedValue =
          URLDecoder.decode(part.substring(separator + 1), StandardCharsets.UTF_8);
      if (decodedValue.isBlank()) throw invalid();
      if (SECRET_PARAMS.contains(name)) continue;
      if (!ALLOWED_PARAMS.contains(name)) throw invalid();
      if (!apiKey.isEmpty()
          && (part.contains(apiKey)
              || URLDecoder.decode(part, StandardCharsets.UTF_8).contains(apiKey))) {
        throw invalid();
      }
      kept.add(part);
    }
    if (!names.contains("cursor")) throw invalid();
    return String.join("&", kept);
  }

  private static AcquisitionException invalid() {
    return new AcquisitionException(
        MD_RESPONSE_INVALID, "Invalid provider response or continuation");
  }
}
