package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.melg.trading.core.marketdata.AcquisitionException;
import com.melg.trading.core.marketdata.AcquisitionException.Category;
import java.net.URI;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

class MassiveContinuationTest {
  private static final String ORIGIN = "https://api.massive.com";
  private static final URI ORIGIN_URI = URI.create(ORIGIN);
  private static final String PATH = "/futures/v1/aggs/NQZ6";
  private static final String API_KEY = "secret-key-sentinel";
  private static final URI FIRST = URI.create(ORIGIN + PATH);
  private static final String CONTINUATION = ORIGIN + PATH + "?cursor=2";

  @Test
  void acceptsSimpleCursorContinuation() {
    assertEquals(
        URI.create(CONTINUATION),
        MassiveContinuation.forRequest(CONTINUATION, ORIGIN_URI, FIRST, API_KEY));
    assertEquals(URI.create(CONTINUATION), validate(CONTINUATION));
  }

  @Test
  void rejectsNullBlankAndMalformedContinuationValues() {
    assertInvalidContinuation(null);
    assertInvalidContinuation("");
    assertInvalidContinuation("   ");
    assertInvalidContinuation("not a uri");
    assertInvalidContinuation(ORIGIN);
  }

  @Test
  void rejectsMalformedQueryParts() {
    for (String query :
        List.of(
            "?",
            "?cursor",
            "?cursor=2&sort",
            "?cursor=2&limit=",
            "?cursor=2&limit=%20",
            "?cursor=2&&sort=window_start.asc",
            "?cursor=2&",
            "?&cursor=2",
            "?cursor=2&apiKey",
            "?cursor=2&apiKey=")) {
      assertInvalidContinuation(ORIGIN + PATH + query);
    }
  }

  @Test
  void requiresExactlyOneNonblankCursor() {
    for (String query :
        List.of(
            "?limit=10",
            "?sort=window_start.asc",
            "?apiKey=" + API_KEY,
            "?cursor=",
            "?cursor=%20",
            "?cursor=2&cursor=3",
            "?cursor=2&CURSOR=3")) {
      assertInvalidContinuation(ORIGIN + PATH + query);
    }
  }

  @Test
  void comparesQueryNamesCaseInsensitively() {
    URI first = URI.create(ORIGIN + PATH + "?SORT=window_start.asc&Limit=50000");
    URI continuation = URI.create(ORIGIN + PATH + "?cursor=2&sort=window_start.asc&limit=50000");
    assertEquals(
        continuation,
        MassiveContinuation.forRequest(continuation.toString(), ORIGIN_URI, first, API_KEY));

    URI lowercaseFirst = URI.create(ORIGIN + PATH + "?sort=window_start.asc&limit=50000");
    URI uppercaseContinuation =
        URI.create(ORIGIN + PATH + "?cursor=2&SORT=window_start.asc&LIMIT=50000");
    assertEquals(
        uppercaseContinuation,
        MassiveContinuation.forRequest(
            uppercaseContinuation.toString(), ORIGIN_URI, lowercaseFirst, API_KEY));
  }

  @Test
  void rejectsExplicitNonCursorParametersThatDifferFromTrustedFirst() {
    URI first = URI.create(ORIGIN + PATH + "?sort=window_start.asc&limit=50000");
    assertInvalid(() ->
        MassiveContinuation.forRequest(
            ORIGIN + PATH + "?cursor=2&limit=100", ORIGIN_URI, first, API_KEY));
    assertInvalid(() ->
        MassiveContinuation.forRequest(
            ORIGIN + PATH + "?cursor=2&resolution=1min", ORIGIN_URI, first, API_KEY));
    assertInvalid(() ->
        MassiveContinuation.forRequest(
            ORIGIN + PATH + "?cursor=2&sort=window_start%2Edesc", ORIGIN_URI, first, API_KEY));
    assertInvalid(() ->
        MassiveContinuation.forRequest(
            ORIGIN + PATH + "?cursor=2&limit=10", ORIGIN_URI, FIRST, API_KEY));
  }

  @Test
  void comparesNonCursorParameterValuesAfterDecoding() {
    URI first = URI.create(ORIGIN + PATH + "?sort=window_start.asc&limit=50000");
    String value = ORIGIN + PATH + "?cursor=2&sort=window_start%2Easc&limit=50000";
    assertEquals(
        URI.create(value), MassiveContinuation.forRequest(value, ORIGIN_URI, first, API_KEY));
  }

  @Test
  void acceptsCursorOnlyContinuationWhenTrustedFirstHasParameters() {
    URI first = URI.create(ORIGIN + PATH + "?resolution=1min&sort=window_start.asc&limit=50000");
    assertEquals(
        URI.create(CONTINUATION),
        MassiveContinuation.forRequest(CONTINUATION, ORIGIN_URI, first, API_KEY));
  }

  @Test
  void rejectsDuplicateNonCursorParameters() {
    assertInvalidContinuation(
        ORIGIN + PATH + "?cursor=2&sort=window_start.asc&sort=window_start.asc");
    assertInvalidContinuation(ORIGIN + PATH + "?cursor=2&limit=50000&LIMIT=50000");
    assertInvalidContinuation(ORIGIN + PATH + "?cursor=2&apiKey=a&APIKEY=b");
    assertInvalid(() ->
        MassiveContinuation.forRequest(
            CONTINUATION,
            ORIGIN_URI,
            URI.create(ORIGIN + PATH + "?sort=window_start.asc&sort=window_start.asc"),
            API_KEY));
    assertInvalid(() ->
        MassiveContinuation.forRequest(
            CONTINUATION,
            ORIGIN_URI,
            URI.create(ORIGIN + PATH + "?SORT=window_start.asc&sort=window_start.asc"),
            API_KEY));
  }

  @Test
  void stripsRecognizedCredentialParameters() {
    String value =
        ORIGIN
            + PATH
            + "?ApiKey="
            + API_KEY
            + "&cursor=2&token=abc&api_key=k&api-key=k&key=k&access_token=k&authorization=k";
    assertEquals(
        URI.create(CONTINUATION),
        MassiveContinuation.forRequest(value, ORIGIN_URI, FIRST, API_KEY));
    assertEquals(URI.create(CONTINUATION), validate(value));
  }

  @Test
  void rejectsUnknownCredentialShapedParameters() {
    for (String param :
        List.of("client_secret=abc", "session_token=abc", "secret=abc", "password=abc")) {
      assertInvalidContinuation(ORIGIN + PATH + "?cursor=2&" + param);
    }
  }

  @Test
  void rejectsCredentialValueInsideContinuation() {
    assertInvalidContinuation(ORIGIN + PATH + "?cursor=" + API_KEY);
    assertInvalidContinuation(ORIGIN + PATH + "?cursor=secret%2Dkey-sentinel");
    assertInvalidContinuation(ORIGIN + PATH + "?cursor=2&sort=" + API_KEY);
    assertInvalidContinuation(ORIGIN + PATH + "?cursor=2&sort=secret%2Dkey-sentinel");
  }

  @Test
  void rejectsInvalidPercentEscapes() {
    assertInvalidContinuation(ORIGIN + PATH + "?cursor=%ZZ");
    assertInvalidContinuation(ORIGIN + PATH + "?cursor=2&sort=%");
    assertInvalidContinuation(ORIGIN + PATH + "?cursor=2&apiKey=%ZZ");
  }

  @Test
  void acceptsExplicitDefaultPortContinuation() {
    String value = "https://api.massive.com:443" + PATH + "?cursor=2";
    assertEquals(
        URI.create(value), MassiveContinuation.forRequest(value, ORIGIN_URI, FIRST, API_KEY));
    assertEquals(URI.create(value), validate(value));
  }

  @Test
  void acceptsExplicitDefaultHttpPortWhenOriginUsesHttp() {
    URI origin = URI.create("http://api.massive.com");
    String value = "http://api.massive.com:80" + PATH + "?cursor=2";
    assertEquals(URI.create(value), MassiveContinuation.validate(value, origin, PATH, API_KEY));
  }

  @Test
  void rejectsExplicitNonDefaultPortContinuation() {
    assertInvalidContinuation("https://api.massive.com:444" + PATH + "?cursor=2");
  }

  @Test
  void rejectsForeignOriginPathUserInfoFragmentAndNonNormalizedPaths() {
    for (String value :
        List.of(
            "https://evil.example" + PATH + "?cursor=2",
            "http://api.massive.com" + PATH + "?cursor=2",
            "https://api.massive.com:444" + PATH + "?cursor=2",
            "https://user@api.massive.com" + PATH + "?cursor=2",
            "https://user:pass@api.massive.com" + PATH + "?cursor=2",
            ORIGIN + "/futures/v1/aggs/ESZ6?cursor=2",
            ORIGIN + PATH + "/extra?cursor=2",
            ORIGIN + PATH + "?cursor=2#fragment",
            ORIGIN + "/futures/v1/aggs/./NQZ6?cursor=2",
            ORIGIN + "/futures/v1/aggs/x/../NQZ6?cursor=2",
            ORIGIN + "/futures/v1/aggs/%4eQZ6?cursor=2")) {
      assertInvalidContinuation(value);
    }
    assertInvalid(() ->
        MassiveContinuation.validate(
            ORIGIN + "/futures/v1/aggs/./NQZ6?cursor=2",
            ORIGIN_URI,
            "/futures/v1/aggs/./NQZ6",
            API_KEY));
    assertInvalid(() ->
        MassiveContinuation.validate(
            ORIGIN + "/futures/v1/aggs/x/../NQZ6?cursor=2",
            ORIGIN_URI,
            "/futures/v1/aggs/x/../NQZ6",
            API_KEY));
    assertInvalid(() ->
        MassiveContinuation.validate(
            ORIGIN + "/futures/v1/aggs/%4eQZ6?cursor=2",
            ORIGIN_URI,
            "/futures/v1/aggs/%4eQZ6",
            API_KEY));
  }

  private static URI validate(String value) {
    return MassiveContinuation.validate(value, ORIGIN_URI, PATH, API_KEY);
  }

  private static void assertInvalidContinuation(String value) {
    assertInvalid(() -> validate(value));
    assertInvalid(() -> MassiveContinuation.forRequest(value, ORIGIN_URI, FIRST, API_KEY));
  }

  private static void assertInvalid(Executable action) {
    AcquisitionException error = assertThrows(AcquisitionException.class, action);
    assertEquals(Category.MD_RESPONSE_INVALID, error.category());
  }
}
