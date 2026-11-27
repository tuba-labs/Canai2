package org.tubalabs.canai.integration.path;

import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.problems.Problem;
import org.tubalabs.canai.problems.ProblemLevel;
import org.tubalabs.canai.problems.ProblemProvider;

@Component
@RequiredArgsConstructor
public class PathToolManager implements ProblemProvider {
  private final List<PathTool> supportedTools;

  public List<PathTool> getSupportedTools() {
    return supportedTools;
  }

  @Override
  public List<Problem> problems() {
    return supportedTools.stream()
        .filter(f -> !f.isAvailable())
        .map(t -> new Problem(t.name(),
            "Tool '%s' is not available on host".formatted(t.name()),
            t.isCritical() ? ProblemLevel.CRITICAL : ProblemLevel.WARN))
        .toList();
  }
}
