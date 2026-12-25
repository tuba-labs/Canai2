package org.tubalabs.canai.app.dream;

import java.util.UUID;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Dream;

record DreamBatchDbo(UUID run, int index, UUID exchange, Dream reply) {
}
