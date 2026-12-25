package org.tubalabs.canai.app.usage;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.tubalabs.canai.integration.ai.EngineChoice;

public record Dimensions(List<String> categories, String harness, String model, String effort,
                         String work) {
  public static final String UNKNOWN = "Unattributed";

  public Dimensions {
    if ("MICRO_IMPLEMENTATION".equals(work)) {
      work = "IMPLEMENTATION";
    }
  }

  public static Dimensions of(List<String> categories, EngineChoice engine, String work) {
    return new Dimensions(categories.isEmpty() ? List.of(UNKNOWN)
        : categories.stream().distinct().sorted().toList(),
        engine.harness() == null ? UNKNOWN : engine.harness(),
        engine.mode() == null ? UNKNOWN : engine.mode().modelName(),
        engine.effort() == null ? UNKNOWN : engine.effort().name(), work);
  }

  public static Dimensions independent(String work) {
    return new Dimensions(List.of(UNKNOWN), UNKNOWN, UNKNOWN, UNKNOWN, work);
  }

  public Map<String, List<String>> values() {
    final Map<String, List<String>> values = new LinkedHashMap<>();
    values.put("Category", categories);
    values.put("Harness", List.of(harness));
    values.put("Model", List.of(model));
    values.put("Effort", List.of(effort));
    values.put("Work type", List.of(work));
    return values;
  }
}
