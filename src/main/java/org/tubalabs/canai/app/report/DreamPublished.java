package org.tubalabs.canai.app.report;

import java.net.URI;

public record DreamPublished(String board, DreamPostDbo finding, URI url) {
}
