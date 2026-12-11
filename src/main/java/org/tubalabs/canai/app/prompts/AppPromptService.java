package org.tubalabs.canai.app.prompts;

import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.integration.ai.prompts.PromptCatalog;
import org.tubalabs.canai.integration.ai.prompts.template.PromptTemplate.Origin;
import org.tubalabs.canai.integration.ai.prompts.template.PromptTemplates;

@Service
public class AppPromptService extends PromptTemplates {
  public AppPromptService(CanaiRuntimeDirectory runtime, PromptCatalog catalog) {
    super(catalog, runtime.path(), runtime.path().resolve("prompts"), Origin.APP, catalog::bundled);
  }
}
