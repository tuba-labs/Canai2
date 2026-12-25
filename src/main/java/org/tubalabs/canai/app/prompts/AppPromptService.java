package org.tubalabs.canai.app.prompts;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.restart.OwnershipAcquired;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.board.configuration.RetiredPrompts;
import org.tubalabs.canai.integration.ai.prompts.PromptCatalog;
import org.tubalabs.canai.integration.ai.prompts.contract.DirectReply;
import org.tubalabs.canai.integration.ai.prompts.template.PromptTemplate.Origin;
import org.tubalabs.canai.integration.ai.prompts.template.PromptTemplates;

@Service
public class AppPromptService extends PromptTemplates {
  private final CanaiRuntimeDirectory runtime;

  public AppPromptService(CanaiRuntimeDirectory runtime, PromptCatalog catalog) {
    super(catalog, runtime.path(), runtime.path().resolve("prompts"), Origin.APP, catalog::bundled);
    this.runtime = runtime;
  }

  @EventListener(OwnershipAcquired.class)
  void migrate() throws IOException {
    RetiredPrompts.remove(runtime.path());
  }

  /** App-only operation with no board template or ticket placeholders. */
  public String modelPricing(String context) throws IOException {
    return new ClassPathResource("prompts/app/model-pricing.md")
        .getContentAsString(StandardCharsets.UTF_8) + DirectReply.PRICING.format() + context;
  }
}
