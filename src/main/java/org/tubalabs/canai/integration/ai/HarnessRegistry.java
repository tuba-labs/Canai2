package org.tubalabs.canai.integration.ai;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class HarnessRegistry {
  private final Map<String, Harness> harnesses;

  public HarnessRegistry(List<Harness> harnesses) {
    this(harnesses, Optional.empty());
  }

  @Autowired
  public HarnessRegistry(List<Harness> harnesses, Optional<UnaryOperator<Harness>> wrapper) {
    this.harnesses = harnesses.stream().map(wrapper.orElseGet(UnaryOperator::identity))
        .collect(Collectors.toUnmodifiableMap(Harness::id, Function.identity()));
  }

  public List<Harness> all() {
    return harnesses.values().stream()
        .sorted(Comparator.comparing(Harness::name).thenComparing(Harness::id))
        .toList();
  }

  public Optional<Harness> find(String id) {
    return id == null ? Optional.empty() : Optional.ofNullable(harnesses.get(id));
  }

  public List<Harness> installed() {
    return all().stream().filter(Harness::enabled).toList();
  }

  public Map<String, List<AIModel>> modelsByHarness() {
    return all().stream().collect(Collectors.toUnmodifiableMap(Harness::id,
        harness -> harness.supportedChoices().stream().map(EngineChoice::mode)
            .filter(Objects::nonNull).distinct().toList()));
  }

  public Optional<String> onlyId() {
    return harnesses.size() == 1
        ? Optional.of(harnesses.keySet().iterator().next()) : Optional.empty();
  }
}
