package com.melg.trading.core.strategy;

import com.melg.trading.core.analysis.CapabilityId;
import java.util.List;

/** Capability identifiers shared by the TTFM detectors and the restricted strategy profile. */
public final class TtfmCapabilities {
  public static final CapabilityId BIAS = new CapabilityId("ttfm.bias.v1");
  public static final CapabilityId WICK = new CapabilityId("ttfm.wick.v1");
  public static final CapabilityId CONTEXT = new CapabilityId("ttfm.context.v1");
  public static final CapabilityId CISD = new CapabilityId("ttfm.cisd.v1");
  public static final CapabilityId ALIGNMENT = new CapabilityId("ttfm.alignment.v1");
  public static final CapabilityId OBJECTIVE = new CapabilityId("ttfm.objective.v1");
  public static final List<CapabilityId> ALL =
      List.of(BIAS, WICK, CONTEXT, CISD, ALIGNMENT, OBJECTIVE);

  private TtfmCapabilities() {}
}
