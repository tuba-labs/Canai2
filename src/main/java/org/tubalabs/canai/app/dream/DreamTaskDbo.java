package org.tubalabs.canai.app.dream;

import org.tubalabs.canai.app.settings.DreamApprovalDbo;

record DreamTaskDbo(DreamAssignment assignment, boolean full, String categories,
                    DreamApprovalDbo approval) {
}
