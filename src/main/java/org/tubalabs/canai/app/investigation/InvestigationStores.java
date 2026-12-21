package org.tubalabs.canai.app.investigation;

import java.io.IOException;
import org.tubalabs.canai.board.investigation.InvestigationConflict;
import org.tubalabs.canai.board.investigation.InvestigationDbo;
import org.tubalabs.canai.board.investigation.InvestigationMessage;
import org.tubalabs.canai.board.investigation.InvestigationStore;

/** Two tabs can submit the same draft with different modes. Only the first can save it. */
record InvestigationStores(InvestigationStore ordinary, InvestigationStore local) {
  synchronized void start(InvestigationDbo item, InvestigationMessage message)
      throws IOException {
    if (ordinary.exists(item.id()) || local.exists(item.id())) {
      throw new InvestigationConflict("This investigation already exists. Reload to continue.");
    }
    final InvestigationStore store = item.privateChat() ? local : ordinary;
    store.start(item, message);
  }
}
