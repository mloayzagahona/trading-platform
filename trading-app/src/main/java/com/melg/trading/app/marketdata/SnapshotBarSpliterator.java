package com.melg.trading.app.marketdata;

import com.melg.trading.core.marketdata.SnapshotBar;
import com.melg.trading.core.marketdata.SnapshotException;
import java.sql.SQLException;
import java.util.Spliterator;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Lazy spliterator over one pinned snapshot cursor with owned resource cleanup. */
final class SnapshotBarSpliterator implements Spliterator<SnapshotBar> {
  private final ControlledSnapshotSql.BarsCursor cursor;
  private final BooleanSupplier closed;
  private final Consumer<ControlledSnapshotSql.BarsCursor> closeCursor;
  private final Runnable onExhausted;

  SnapshotBarSpliterator(
      ControlledSnapshotSql.BarsCursor cursor,
      BooleanSupplier closed,
      Consumer<ControlledSnapshotSql.BarsCursor> closeCursor,
      Runnable onExhausted) {
    this.cursor = cursor;
    this.closed = closed;
    this.closeCursor = closeCursor;
    this.onExhausted = onExhausted;
  }

  @Override
  public boolean tryAdvance(Consumer<? super SnapshotBar> action) {
    if (closed.getAsBoolean()) {
      closeCursor.accept(cursor);
      throw new SnapshotException("MD_SNAPSHOT_UNAVAILABLE", "snapshot handle is closed");
    }
    try {
      if (!cursor.advance()) {
        onExhausted.run();
        return false;
      }
      action.accept(cursor.next());
      return true;
    } catch (SQLException exception) {
      closeCursor.accept(cursor);
      throw new SnapshotException("MD_SNAPSHOT_UNAVAILABLE", "snapshot range read failed");
    } catch (SnapshotException exception) {
      closeCursor.accept(cursor);
      throw exception;
    } catch (RuntimeException exception) {
      closeCursor.accept(cursor);
      throw new SnapshotException("MD_SNAPSHOT_UNAVAILABLE", "snapshot range read failed");
    }
  }

  @Override
  public Spliterator<SnapshotBar> trySplit() {
    return null;
  }

  @Override
  public long estimateSize() {
    return Long.MAX_VALUE;
  }

  @Override
  public int characteristics() {
    return Spliterator.ORDERED | Spliterator.NONNULL;
  }
}
