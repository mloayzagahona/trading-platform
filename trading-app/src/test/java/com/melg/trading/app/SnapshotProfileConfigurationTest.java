package com.melg.trading.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.app.marketdata.SnapshotAccess;
import com.melg.trading.app.marketdata.SnapshotComposition;
import com.melg.trading.app.marketdata.TimescaleAggregatePreparation;
import com.melg.trading.app.marketdata.TimescaleRollPreparation;
import com.melg.trading.app.marketdata.TimescaleSnapshotPublisher;
import com.melg.trading.app.marketdata.TimescaleSnapshotRepository;
import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.AccessScope.Operation;
import com.melg.trading.core.marketdata.DataAccessDeniedException;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.RevocationCoordinator;
import com.melg.trading.core.marketdata.RevocationGate;
import com.melg.trading.core.marketdata.SnapshotPublisher;
import com.melg.trading.core.marketdata.SnapshotRepository;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

class SnapshotProfileConfigurationTest {
  @Test
  void readerRoleWiresOnlySnapshotRepository() {
    try (var context = SnapshotProfileTestSupport.context(DatabaseProfileProperties.READER, null)) {
      assertInstanceOf(
          TimescaleSnapshotRepository.class, context.getBean(SnapshotRepository.class));
      RevocationGate revocations = context.getBean(RevocationGate.class);
      assertInstanceOf(RevocationCoordinator.class, revocations);
      assertNotSame(RevocationGate.NONE, revocations);
      assertFalse(context.containsBean("snapshotAggregatePreparation"));
      assertFalse(context.containsBean("snapshotRollPreparation"));
      assertFalse(context.containsBean("snapshotPublisher"));
    }
  }

  @Test
  void writerRoleWiresPreparationAndPublisherWithoutRepository() {
    try (var context = SnapshotProfileTestSupport.context(DatabaseProfileProperties.WRITER, null)) {
      assertNotNull(context.getBean(TimescaleAggregatePreparation.class));
      assertNotNull(context.getBean(TimescaleRollPreparation.class));
      assertInstanceOf(TimescaleSnapshotPublisher.class, context.getBean(SnapshotPublisher.class));
      assertInstanceOf(RevocationCoordinator.class, context.getBean(RevocationGate.class));
      assertTrue(context.getBeansOfType(SnapshotRepository.class).isEmpty());
    }
  }

  @Test
  void offlineProfileLeavesD4AdaptersUnwired() {
    var context = new AnnotationConfigApplicationContext();
    context
        .getEnvironment()
        .getPropertySources()
        .addFirst(new MapPropertySource("test", Map.of("trading.profile", "offline")));
    context.register(DatabaseProfileConfiguration.class);
    context.refresh();
    try (context) {
      assertTrue(context.getBeansOfType(SnapshotRepository.class).isEmpty());
      assertTrue(context.getBeansOfType(SnapshotPublisher.class).isEmpty());
      assertTrue(context.getBeansOfType(SnapshotAccess.class).isEmpty());
      assertTrue(context.getBeansOfType(RevocationGate.class).isEmpty());
      assertTrue(context.getBeansOfType(DataSource.class).isEmpty());
    }
  }

  @Test
  void suppliedCompositionProvidesTrustedScopesAndDefaultFailsClosed() {
    DatasetId id = new DatasetId("11111111-1111-1111-1111-111111111111");
    SnapshotComposition composition = SnapshotProfileTestSupport.composition(id);
    try (var context =
        SnapshotProfileTestSupport.context(DatabaseProfileProperties.READER, composition)) {
      SnapshotAccess access = context.getBean(SnapshotAccess.class);
      AccessScope scope = access.requireDataset(Operation.REPLAY, id);
      assertEquals(Operation.REPLAY, scope.operation());
      assertEquals("source", scope.source());
      assertEquals("account", scope.account());
    }
    try (var context = SnapshotProfileTestSupport.context(DatabaseProfileProperties.READER, null)) {
      SnapshotAccess access = context.getBean(SnapshotAccess.class);
      assertThrows(
          DataAccessDeniedException.class, () -> access.requireDataset(Operation.REPLAY, id));
    }
  }
}
