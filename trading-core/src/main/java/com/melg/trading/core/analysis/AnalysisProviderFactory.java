package com.melg.trading.core.analysis;

/** Factory for isolated per-run analysis instances. */
public interface AnalysisProviderFactory {
  AnalysisProviderDescriptor descriptor();

  AnalysisInstance createInstance();
}
