package org.tubalabs.canai.integration.ai.prompts;

import java.io.IOException;

public interface PromptGeneratorService {

  RenderedPrompt render(PromptType type, PromptInput input) throws IOException;
}
