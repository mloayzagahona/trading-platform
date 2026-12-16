package com.melg.trading.core.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class CapabilityIdTest {
  @Test
  void acceptsNonblankIdsAndRetainsTheirValue() {
    assertEquals("average.v1", new CapabilityId("average.v1").value());
    assertEquals(new CapabilityId("average.v1"), new CapabilityId("average.v1"));
  }

  @Test
  void rejectsNullAndBlankIds() {
    assertThrows(NullPointerException.class, () -> new CapabilityId(null));
    assertThrows(IllegalArgumentException.class, () -> new CapabilityId(""));
    assertThrows(IllegalArgumentException.class, () -> new CapabilityId(" \t"));
  }

  @Test
  void exposesReadinessAndApiVersion() {
    assertEquals(Readiness.READY, Readiness.valueOf("READY"));
    assertEquals(Readiness.NOT_READY, Readiness.valueOf("NOT_READY"));
    assertFalse(AnalysisApi.CURRENT.isBlank());
  }
}
