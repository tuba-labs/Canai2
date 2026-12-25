package org.tubalabs.canai.app.submission;

import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.tubalabs.canai.board.knowledge.KnowledgeSnapshot;
import org.tubalabs.canai.board.ticket.evidence.EvidenceText;
import org.tubalabs.canai.integration.ai.HarnessRequest;

/** Count the final input, using section boundaries only for attribution. Never echo input. */
record SubmissionSize(long prompt, int instructions, int map, int update, String repository) {
  private static final Pattern ENTRY = Pattern.compile("^ *- id: \"?([a-f0-9-]{36})\"?\\s*$");

  static SubmissionSize measure(HarnessRequest request, int delivered) {
    final int prompt = bytes(request.prompt());
    final int instructions = request.counters().instructionBytes();
    if (request.repositoryFork().isEmpty()) {
      return new SubmissionSize(prompt, instructions, 0, 0, "not supplied separately");
    }
    if (delivered <= 0) {
      return new SubmissionSize(prompt, instructions, 0, 0, delivered == 0
          ? "prepared but skipped" : "measurement unavailable (excluded)");
    }
    return new SubmissionSize(prompt, instructions, delivered,
        bytes(request.repositoryFork().get().update()), "supplied");
  }

  long total() {
    return prompt + instructions + map + update;
  }

  PromptWarningDbo warning(String subject, String workflow, int threshold, String text,
      KnowledgeSnapshot knowledge, List<String> categories) {
    final Map<String, Long> parts = new HashMap<>();
    final Set<String> affected = new LinkedHashSet<>();
    final Map<String, String> known = new HashMap<>();
    categories.forEach(name -> known.put("### " + name, name));
    knowledge.products().values().forEach(item -> item.category()
        .forEach(name -> known.put("### " + name, name)));
    knowledge.lessons().values().forEach(item -> item.categories()
        .forEach(name -> known.put("### " + name, name)));
    String section = "Instructions and other input";
    int start = 0;
    while (start < text.length()) {
      final int lf = text.indexOf('\n', start);
      final int end = lf < 0 ? text.length() : lf + 1;
      final String line = text.substring(start, end);
      final String label = line.stripTrailing();
      section = section(section, label);
      final String category = category(knowledge, known, label);
      if (!category.isBlank() && category.equals(EvidenceText.safe(category))) {
        affected.add(category);
        section = "Category " + category;
      }
      parts.merge(section, (long) bytes(line), Long::sum);
      start = end;
    }
    if (instructions > 0) {
      parts.put("Harness instructions", (long) instructions);
    }
    if (map > 0) {
      parts.put("Repository map", (long) map);
      parts.put("Revision update", (long) update);
    }
    final String breakdown = parts.entrySet().stream()
        .sorted(Map.Entry.comparingByValue(Comparator.reverseOrder()))
        .map(entry -> entry.getKey() + " " + entry.getValue())
        .collect(Collectors.joining(", "));
    return new PromptWarningDbo(UUID.nameUUIDFromBytes(subject.getBytes(StandardCharsets.UTF_8)),
        subject, workflow, total(), threshold, breakdown, String.join(", ", affected),
        repository, false);
  }

  private static String category(KnowledgeSnapshot knowledge, Map<String, String> known,
      String label) {
    final Matcher entry = ENTRY.matcher(label);
    if (!entry.matches()) {
      return known.getOrDefault(label, "");
    }
    final String value = entry.group(1);
    if (!value.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")) {
      return "";
    }
    final UUID id = UUID.fromString(value);
    if (knowledge.products().containsKey(id)) {
      return String.join(", ", knowledge.products().get(id).category());
    }
    return knowledge.lessons().containsKey(id)
        ? String.join(", ", knowledge.lessons().get(id).categories()) : "";
  }

  private static String section(String previous, String line) {
    if (line.startsWith("## Final reply (")) {
      return "Reply contract";
    }
    if (line.startsWith("testingBranch:") || line.startsWith("id: ")
        || line.startsWith("designDocument:") || line.startsWith("operation:")
        || line.startsWith("interviewRounds:") || line.startsWith("comments:")
        || line.startsWith("testResults:")) {
      return "Ticket and feedback";
    }
    if (line.startsWith("## Category instructions")) {
      return "Category instructions";
    }
    if (line.startsWith("productKnowledge:") || line.startsWith("lessons:")) {
      return "Knowledge";
    }
    if (line.startsWith("## ")) {
      return "Instructions and other input";
    }
    if (previous.equals("Reply contract") && line.isEmpty()) {
      return "Task and conversation";
    }
    return previous;
  }

  private static int bytes(String text) {
    return text.getBytes(StandardCharsets.UTF_8).length;
  }
}
