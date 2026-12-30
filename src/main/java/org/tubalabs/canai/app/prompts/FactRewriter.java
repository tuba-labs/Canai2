package org.tubalabs.canai.app.prompts;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.ai.HarnessRunManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;

@Service
@RequiredArgsConstructor
public class FactRewriter {
  private final BoardSettingsManager settings;
  private final BoardPromptManager prompts;
  private final HarnessRegistry harnesses;
  private final CanaiRuntimeDirectory runtime;
  private final HarnessRunManager runs;

  public PromptReply.Fact suggest(BoardBaseDbo board, String text, String instruction)
      throws IOException {
    return (PromptReply.Fact) generate(board, text, instruction, PromptType.FACT_REWRITE);
  }

  public PromptReply.Facts split(BoardBaseDbo board, String text) throws IOException {
    return (PromptReply.Facts) generate(board, text, "", PromptType.FACT_SPLIT);
  }

  private PromptReply generate(BoardBaseDbo board, String text, String instruction,
      PromptType type) throws IOException {
    final BoardSettingsDbo defaults = settings.loadTicketDefaults(board);
    final EngineChoice choice = defaults.suggestedDesignEngine()
        .orElseThrow(() -> new AgentException("Choose a design engine."));
    final Harness harness = harnesses.find(choice.harness()).filter(Harness::enabled)
        .orElseThrow(() -> new AgentException("The design harness is unavailable."));
    final RenderedPrompt prompt = prompts.forBoard(board).render(type,
        new PromptInput.Fact(text, defaults.factLimit()));
    final Path directory = runtime.runs().resolve(board.id()).resolve("fact-rewrite")
        .resolve(UUID.randomUUID().toString());
    final Path workspace = Files.createDirectories(directory.resolve("workspace"));
    final Duration timeout = harness.runTimeout();
    final String guidance = instruction.isBlank() ? "" : "Reviewer wording request (preserve "
        + "the rule and fact limit):\n" + instruction.strip() + "\n\n";
    final HarnessRequest request = new HarnessRequest(choice, guidance + prompt.text(),
        workspace, directory, HarnessRequest.Access.READ_ONLY);
    final HarnessRun run = runs.isolated(harness, request, board, type);
    final String reply;
    try {
      reply = HarnessRun.await(run, timeout).response();
    } catch (final AgentException e) {
      runs.cancel(run);
      throw e;
    }
    return prompt.validateReply(reply);
  }
}
