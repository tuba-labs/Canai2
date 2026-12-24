package org.tubalabs.canai.board.investigation;

import java.io.IOException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("manual-integration")
class CreationLedgerScaleIT extends CreationOrderFixture {
  @Test
  void thousandTicketsOnDisk() throws IOException {
    checkThousandTickets();
  }
}
