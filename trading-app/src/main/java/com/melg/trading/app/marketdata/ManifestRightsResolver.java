package com.melg.trading.app.marketdata;

import com.melg.trading.core.marketdata.PublicationEvidence;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Authoritative rights resolver backed by the operator-maintained rights manifest
 * (SPEC-M1-LCG-001). A thin reference-keyed lookup: a known reference resolves to the manifest
 * entry's real validity window; an unknown reference resolves to no rights so the publication
 * validator fails closed. The resolver performs no window arithmetic — the validator owns the
 * {@code [validFrom, validUntil)} check against the clock — and no request state, so it is safe to
 * inject as a {@code Function<String, Optional<PublicationEvidence.Rights>>}.
 */
public final class ManifestRightsResolver {
  private final Map<String, PublicationEvidence.Rights> manifest;

  public ManifestRightsResolver(Map<String, PublicationEvidence.Rights> manifest) {
    this.manifest = Map.copyOf(Objects.requireNonNull(manifest, "manifest"));
  }

  /** Resolves a rights reference to its manifest window, or empty when the reference is unknown. */
  public Optional<PublicationEvidence.Rights> resolve(String reference) {
    return reference == null ? Optional.empty() : Optional.ofNullable(manifest.get(reference));
  }
}
