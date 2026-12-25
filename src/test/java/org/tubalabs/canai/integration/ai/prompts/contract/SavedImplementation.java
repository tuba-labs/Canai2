package org.tubalabs.canai.integration.ai.prompts.contract;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import org.springframework.core.io.ClassPathResource;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;

public final class SavedImplementation {
  private SavedImplementation() {
  }

  public static String publishedRequest() throws IOException {
    return new ClassPathResource("history/published-request.txt")
        .getContentAsString(StandardCharsets.UTF_8);
  }

  public static String example(String version) throws IOException {
    return ReplySchema.read(version).examples().getFirst();
  }

  public static ResponseContract withGoals(Map<UUID, String> goals) throws IOException {
    final ReplySchema schema = ReplySchema.read("implementation-v9")
        .withWorkflowOutcomes(ReplySchema.read("questions-v1"), ReplySchema.read("failure-v1"));
    return GoalContract.build(ReplyKind.IMPLEMENTATION, schema.json(), goals);
  }

  public static ResponseContract prior(String version) throws IOException {
    final ReplySchema schema = priorWorkflow(version).withUsage();
    return new ResponseContract(ReplyKind.IMPLEMENTATION, version, schema.json());
  }

  static ReplySchema priorWorkflow(String version) throws IOException {
    final ReplySchema questions = ReplySchema.read("questions-v1")
        .withQuestionItems(ReplySchema.read("question-v3-original"));
    return ReplySchema.read(version)
        .withWorkflowOutcomes(questions, ReplySchema.read("failure-v1"));
  }

  public static ResponseContract review(Map<UUID, String> goals) throws IOException {
    return GoalContract.review(prior("implementation-v12").definition(), goals);
  }

  public static RenderedPrompt prompt(String version) throws IOException {
    final ReplySchema schema = ReplySchema.read(version)
        .withWorkflowOutcomes(ReplySchema.read("questions-v1"), ReplySchema.read("failure-v1"));
    final String text = "## Final reply (" + version + ")\n" + schema.json() + "\nTicket";
    return new RenderedPrompt(PromptType.IMPLEMENTATION, text,
        new PromptContracts().forSavedWorkflow(ReplyKind.IMPLEMENTATION, text));
  }
}
