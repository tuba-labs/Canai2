package org.tubalabs.canai.board.memories;

import org.tubalabs.canai.board.knowledge.KnowledgeOrigin;

/** Metadata for a published set of suggestions and lessons. */
record KnowledgePublicationDbo(KnowledgeOrigin origin, int iteration, String verified, long order) {
}
