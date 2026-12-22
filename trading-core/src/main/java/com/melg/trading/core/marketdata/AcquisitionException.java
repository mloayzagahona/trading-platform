package com.melg.trading.core.marketdata;

import java.util.Objects;

/** Typed acquisition failure with a safe diagnostic category. */
public final class AcquisitionException extends RuntimeException {
  public enum Category {
    MD_PLAN_INVALID,
    MD_METADATA_UNKNOWN,
    MD_SCHEDULE_UNKNOWN,
    MD_BUDGET_DENIED,
    MD_DEADLINE,
    MD_RESPONSE_INVALID,
    MD_ARCHIVE_INVALID,
    MD_CHECKPOINT_INVALID,
    MD_COVERAGE_UNRESOLVED,
    MD_LABEL_UNRESOLVED
  }

  private final Category category;

  public AcquisitionException(Category category, String reason) {
    super(category + ": " + reason);
    this.category = Objects.requireNonNull(category, "category");
  }

  public Category category() {
    return category;
  }
}
