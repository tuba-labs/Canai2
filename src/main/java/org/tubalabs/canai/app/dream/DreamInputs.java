package org.tubalabs.canai.app.dream;

import java.util.List;
import java.util.UUID;
import org.tubalabs.canai.integration.git.DreamFile;

/** The exact ordered batch inputs must survive later edits and partially completed sibling jobs. */
record DreamInputs(UUID run, String from, String base, List<String> archives,
                   List<DreamCheckDbo> checks, List<DreamFile> files) {
}
