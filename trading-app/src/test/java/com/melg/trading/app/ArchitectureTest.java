package com.melg.trading.app;

import static com.tngtech.archunit.base.DescribedPredicate.not;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaConstructorCall;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;

class ArchitectureTest {
  private static final String CORE = "com.melg.trading.core..";
  private static final String APP = "com.melg.trading.app..";
  private static final String ANALYSIS = "com.melg.trading.analysis..";
  private static final JavaClasses PRODUCTION =
      new ClassFileImporter()
          .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
          .importPackages("com.melg.trading");

  @Test
  void dataSourceConstructionStaysBehindTheProfileFactory() {
    var bypasses =
        PRODUCTION.stream()
            .flatMap(type -> type.getConstructorCallsFromSelf().stream())
            .filter(call -> call.getTargetOwner().isAssignableTo(DataSource.class))
            .filter(call ->
                !call.getOriginOwner().isEquivalentTo(DatabaseProfileConfiguration.class)
                    || !call.getOrigin().getName().equals("createDataSource"))
            .map(JavaConstructorCall::getDescription)
            .toList();
    assertTrue(bypasses.isEmpty(), () -> "Data source factory bypasses: " + bypasses);
  }

  @Test
  void coreUsesOnlyJdkAndCoreTypes() {
    classes()
        .that()
        .resideInAPackage(CORE)
        .should()
        .onlyDependOnClassesThat()
        .resideInAnyPackage("java..", CORE)
        .allowEmptyShould(true)
        .check(PRODUCTION);
  }

  @Test
  void engineModulesDoNotReferenceOtherEnginesOrTheApp() {
    for (String engine : new String[] {"marketdata", "analysis", "strategies", "backtesting"}) {
      String ownPackage = "com.melg.trading." + engine + "..";
      noClasses()
          .that()
          .resideInAPackage(ownPackage)
          .should()
          .dependOnClassesThat(
              resideInAPackage("com.melg.trading..").and(not(resideInAnyPackage(ownPackage, CORE))))
          .allowEmptyShould(true)
          .check(PRODUCTION);
    }
  }

  @Test
  void frameworkTypesStayInTheirOwningModules() {
    noClasses()
        .that()
        .resideOutsideOfPackage(APP)
        .should()
        .dependOnClassesThat()
        .resideInAPackage("org.springframework..")
        .allowEmptyShould(true)
        .check(PRODUCTION);
    noClasses()
        .that()
        .resideOutsideOfPackage(ANALYSIS)
        .should()
        .dependOnClassesThat()
        .resideInAPackage("org.ta4j..")
        .check(PRODUCTION);
    noClasses()
        .should()
        .dependOnClassesThat()
        .resideInAPackage("com.ib.client..")
        .check(PRODUCTION);
  }

  @Test
  void inspectionIncludesTheApplicationEntryPoint() {
    assertTrue(PRODUCTION.contain(TradingApplication.class));
  }

  @Test
  void inspectionIncludesTheNewCoreContractsSoTheJdkOnlyRuleIsNotVacuous() {
    assertTrue(PRODUCTION.contain(com.melg.trading.core.ExchangeCalendar.class));
    assertTrue(PRODUCTION.contain(com.melg.trading.core.ReplayRange.class));
    assertTrue(PRODUCTION.contain(com.melg.trading.core.MarketSnapshot.class));
    assertTrue(PRODUCTION.contain(com.melg.trading.core.MarketSnapshotListener.class));
    assertTrue(PRODUCTION.contain(com.melg.trading.core.Timeframe.class));
    assertTrue(PRODUCTION.contain(com.melg.trading.core.BarAggregation.class));
    assertTrue(PRODUCTION.contain(com.melg.trading.core.strategy.StrategyProfileDescriptor.class));
    assertTrue(PRODUCTION.contain(com.melg.trading.core.strategy.StrategyArbiter.class));
    assertTrue(PRODUCTION.contain(com.melg.trading.core.strategy.TradeIntent.class));
    assertTrue(PRODUCTION.contain(com.melg.trading.core.strategy.StrategyEvaluationListener.class));
    assertTrue(PRODUCTION.contain(com.melg.trading.core.analysis.EvidenceResult.class));
    assertTrue(PRODUCTION.contain(com.melg.trading.core.marketdata.AcquisitionPlan.class));
    assertTrue(
        PRODUCTION.contain(com.melg.trading.core.marketdata.HistoricalMarketDataProvider.class));
    assertTrue(PRODUCTION.contain(com.melg.trading.core.marketdata.RawPage.class));
    assertTrue(PRODUCTION.contain(com.melg.trading.core.marketdata.AcquisitionException.class));
    assertTrue(
        PRODUCTION.contain(com.melg.trading.core.marketdata.MarketDataMetadataProvider.class));
    assertTrue(PRODUCTION.contain(com.melg.trading.core.marketdata.MarketDataPageProvider.class));
  }
}
