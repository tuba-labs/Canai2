package org.tubalabs.canai.app.ai;

import static org.mockito.Mockito.mock;

import java.util.Optional;
import org.tubalabs.canai.app.board.data.BoardMcpAccess;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.ModelPricingService;
import org.tubalabs.canai.app.usage.UsageCollector;
import org.tubalabs.canai.app.usage.UsageHistory;

/** Read-only fixture with real local attempt and cancellation recording. */
public final class MeasuredRuns extends HarnessRunManager {
  public MeasuredRuns(BoardSettingsManager settings, BoardMcpAccess access, UsageHistory history) {
    super(settings, Optional.of(access), new HarnessActivity(),
        Optional.of(new UsageCollector(history, mock(ModelPricingService.class), null)));
  }
}
