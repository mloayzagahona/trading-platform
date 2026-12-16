package com.melg.trading.app;

import static com.melg.trading.app.AnalysisReplayFixture.OUTPUT;
import static com.melg.trading.app.AnalysisReplayFixture.firstBar;
import static com.melg.trading.app.AnalysisReplayFixture.readyProvider;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.BarSource;
import com.melg.trading.core.analysis.AnalysisProviderFactory;
import com.melg.trading.core.analysis.CapabilityId;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.core.NestedExceptionUtils;

class AnalysisStartupTest {
  @Test
  void rejectsInvalidPlansBeforeOpeningSource() {
    var other = new CapabilityId("other");
    var one = readyProvider("one", OUTPUT, Set.of());
    assertRejected("duplicate provider ID", one, readyProvider("one", other, Set.of()));
    assertRejected("incompatible", readyProvider("old", OUTPUT, Set.of(), "old"));
    assertRejected("other", readyProvider("missing", OUTPUT, Set.of(other)));
    assertRejected(
        "ambiguous",
        one,
        readyProvider("two", OUTPUT, Set.of()),
        readyProvider("consumer", other, Set.of(OUTPUT)));
    assertRejected(
        "cycle",
        readyProvider("one", OUTPUT, Set.of(other)),
        readyProvider("two", other, Set.of(OUTPUT)));
  }

  private static void assertRejected(String diagnostic, AnalysisProviderFactory... providers) {
    var opened = new AtomicInteger();
    BarSource source =
        () -> {
          opened.incrementAndGet();
          return Stream.of(firstBar());
        };
    var application = TradingApplication.application();
    application.addInitializers(context -> {
      var beans = context.getBeanFactory();
      beans.registerSingleton("testSource", source);
      var factories = List.of(providers);
      for (int index = 0; index < factories.size(); index++) {
        beans.registerSingleton("testProvider" + index, factories.get(index));
      }
    });
    var failure = assertThrows(Exception.class, application::run);
    var cause = NestedExceptionUtils.getMostSpecificCause(failure);
    assertTrue(cause.getMessage().contains(diagnostic), cause::getMessage);
    assertEquals(0, opened.get(), diagnostic);
  }
}
