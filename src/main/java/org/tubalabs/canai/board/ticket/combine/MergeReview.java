package org.tubalabs.canai.board.ticket.combine;

import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentDbo;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryCategoryDbo;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalDbo;
import org.tubalabs.canai.integration.ai.EngineChoice;

public record MergeReview(TicketType type, List<MergeSource> sources,
                          List<TicketMetadata> excluded, List<Redirect> redirects,
                          List<TicketId> external, List<String> blockers) {
  public MergeReview {
    if (type != TicketType.IMPLEMENTATION && type != TicketType.SEQUENTIAL) {
      throw new IllegalArgumentException("Choose Implementation or Sequential subtasks.");
    }
    sources = MergeOrder.initial(sources);
    excluded = List.copyOf(excluded);
    redirects = List.copyOf(redirects);
    blockers = List.copyOf(blockers);
  }

  public MergeReview ordered(List<TicketId> order) {
    return new MergeReview(type, MergeOrder.validate(sources, order), excluded, redirects,
        external, blockers);
  }

  public List<TicketId> ids() {
    return sources.stream().map(MergeSource::id).toList();
  }

  public boolean sequential() {
    return type == TicketType.SEQUENTIAL;
  }

  public String description() {
    final StringBuilder text = new StringBuilder("Merged tickets:");
    for (int index = 0; index < sources.size(); index++) {
      text.append("\n\n#").append(index + 1).append("\n").append(sources.get(index).ticket().text());
    }
    return text.toString();
  }

  public List<String> names() {
    return IntStream.range(0, sources.size())
        .mapToObj(i -> "#" + (i + 1) + " " + sources.get(i).ticket().title()).toList();
  }

  public MergeEngines design() {
    return new MergeEngines(sources.stream().map(s -> s.ticket().suggestedDesignEngine()).toList());
  }

  public MergeEngines implementation() {
    return new MergeEngines(sources.stream()
        .map(s -> s.ticket().suggestedImplementationEngine()).toList());
  }

  public TicketPriority priority() {
    return sources.stream().map(s -> s.ticket().priority()).max(TicketPriority::compareTo)
        .orElseThrow();
  }

  public boolean skipDesign() {
    return sources.stream().allMatch(s -> s.ticket().skipDesign());
  }

  public boolean aiTests() {
    return sources.stream().anyMatch(s -> s.ticket().aiTests());
  }

  public List<String> categories() {
    return sources.stream().flatMap(s -> s.children().categories().stream())
        .map(TicketMemoryCategoryDbo::categoryId).distinct().toList();
  }

  public List<String> goals() {
    return sources.stream().flatMap(s -> s.children().goals().stream())
        .map(TicketTestableGoalDbo::text).toList();
  }

  public List<TicketAttachmentDbo> attachments() {
    return sources.stream().flatMap(s -> s.children().attachments().stream()).toList();
  }

  public TicketDraft draft(String title, EngineChoice design, EngineChoice implementation) {
    TicketFields.title(title);
    return TicketDraft.builder().type(type).title(title).text(description()).priority(priority())
        .aiTests(aiTests()).skipDesign(skipDesign()).branchSuffix("")
        .designEngine(design).implementationEngine(implementation).build();
  }

  public record Redirect(TicketMetadata ticket, List<TicketId> before, long sequence) {
    public List<String> after(List<TicketId> originals) {
      return Stream.concat(before.stream().filter(id -> !originals.contains(id))
          .map(TicketId::value), Stream.of("merged ticket")).toList();
    }
  }
}
