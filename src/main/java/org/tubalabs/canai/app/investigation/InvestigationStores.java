package org.tubalabs.canai.app.investigation;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.board.investigation.InvestigationConflict;
import org.tubalabs.canai.board.investigation.InvestigationDbo;
import org.tubalabs.canai.board.investigation.InvestigationStore;
import org.tubalabs.canai.board.investigation.TurnDbo.Kind;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.integration.ai.EngineChoice;

/** Two tabs can submit the same draft with different modes. Only the first can save it. */
record InvestigationStores(InvestigationStore ordinary, InvestigationStore local) {
  synchronized void start(InvestigationDbo item, Kind kind, String text,
      List<TicketAttachmentUpload> uploads, Optional<EngineChoice> engine) throws IOException {
    if (ordinary.exists(item.id()) || local.exists(item.id())) {
      throw new InvestigationConflict("This investigation already exists. Reload to continue.");
    }
    final InvestigationStore store = item.yolo() ? local : ordinary;
    store.start(item, kind, text, uploads, engine);
  }
}
