package org.tubalabs.canai.integration.ai.prompts.contract;

import java.io.IOException;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;

public final class SavedImplementation {
  private SavedImplementation() {
  }

  public static String example(String version) throws IOException {
    return ReplySchema.read(version).examples().getFirst();
  }

  public static RenderedPrompt prompt(String version) throws IOException {
    final ReplySchema schema = ReplySchema.read(version)
        .withWorkflowOutcomes(ReplySchema.read("questions-v1"), ReplySchema.read("failure-v1"));
    final String text = "## Final reply (" + version + ")\n" + schema.json() + "\nTicket";
    return new RenderedPrompt(PromptType.IMPLEMENTATION, text,
        new PromptContracts().forSavedWorkflow(version.startsWith("micro-")
            ? ReplyKind.MICRO_IMPLEMENTATION : ReplyKind.IMPLEMENTATION, text));
  }
}
