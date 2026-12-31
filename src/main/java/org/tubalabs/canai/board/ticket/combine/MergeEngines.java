package org.tubalabs.canai.board.ticket.combine;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.tubalabs.canai.integration.ai.EngineChoice;

/** Explicit merge preference, independent of catalog order and model availability. */
public record MergeEngines(List<EngineChoice> choices) {
  private static final List<String> RANK = List.of("gpt-6-luna", "gpt-6.1-terra", "gpt-6.1-sol",
      "gpt-6.2-sol", "gpt-6.2-astra", "gpt-6.3-astra");

  public MergeEngines {
    choices = choices.stream().distinct().toList();
  }

  public int preferred() {
    final EngineChoice first = choices.getFirst();
    final boolean same = choices.stream().allMatch(choice ->
        choice.harness().equals(first.harness()) && Objects.equals(choice.mode(), first.mode()));
    if (!same && choices.stream().anyMatch(choice -> rank(choice) < 0)) {
      return -1;
    }
    return choices.indexOf(choices.stream().max(Comparator.comparingInt(MergeEngines::rank)
        .thenComparing(EngineChoice::effort, Comparator.nullsFirst(Comparator.naturalOrder())))
        .orElseThrow());
  }

  private static int rank(EngineChoice choice) {
    return "codex".equals(choice.harness()) && choice.mode() != null
        ? RANK.indexOf(choice.mode().modelName()) : -1;
  }

  public EngineChoice selected(int index) {
    if (index < 0 || index >= choices.size()) {
      throw new IllegalArgumentException("Choose a listed engine for each step.");
    }
    return choices.get(index);
  }
}
