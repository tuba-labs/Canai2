package org.tubalabs.canai.app.dream;

import java.util.Optional;
import org.tubalabs.canai.app.settings.DreamApprovalDbo;

record DreamTaskDbo(DreamAssignment assignment, boolean full, String categories,
                    DreamApprovalDbo approval, Optional<DreamRangeDbo> range) {
  DreamTaskDbo(DreamAssignment assignment, boolean full, String categories,
      DreamApprovalDbo approval) {
    this(assignment, full, categories, approval, Optional.empty());
  }
}
