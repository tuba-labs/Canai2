package org.tubalabs.canai.board.ticket.evidence;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.board.ticket.comments.TicketCommentDbo.AuthorType;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo.State;
import org.tubalabs.canai.board.ticket.input.TicketInputService.Round;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

/** One board. Open only the child repositories required for the requested view. */
@RequiredArgsConstructor
public final class TicketQueries {
  private final TicketGitRepoStorage store;

  private <T> T read(TicketId id, Function<TicketMetadata, T> view) {
    return store.readConsistently(id, () -> {
      final TicketMetadata ticket = store.metadata(id);
      if (ticket.type() == TicketType.YOLO) {
        throw new NoSuchElementException("Unknown ticket");
      }
      return view.apply(ticket);
    });
  }

  public Details ticket(TicketId id) {
    return read(id, ticket -> {
      final TicketSearch search = new TicketSearch(store);
      return new Details(search.summary(ticket, search.categories(id)),
          EvidenceText.safe(store.description(id)), store.goals().list(id, false).stream()
              .map(goal -> new Goal(goal.id(), EvidenceText.safe(goal.text()))).toList(),
          ticket.created(), ticket.responseVersion());
    });
  }

  public Design design(TicketId id) {
    return read(id, ticket -> new Design(id,
        store.design().getDesignDocument(id).map(EvidenceText::safe),
        store.input().transcript(id).stream().map(Interview::from).toList()));
  }

  public Comments comments(TicketId id) {
    return read(id, ticket -> new Comments(id, store.comments().list(id).stream()
        .filter(item -> item.authorType().orElse(AuthorType.HUMAN) == AuthorType.HUMAN)
        .map(item -> new Comment(item.created(), item.status(), item.substate(),
            item.authorType().map(Enum::name).orElse("UNATTRIBUTED"),
            EvidenceText.safe(item.content()))).toList()));
  }

  public TicketTests tests(TicketId id) {
    return read(id, ticket -> TicketTests.read(store, ticket));
  }

  public TicketHistory history(TicketId id) {
    return read(id, ticket -> new HistoryReader(store).read(id));
  }

  public record Details(TicketSummary summary, String description, List<Goal> goals,
                        OffsetDateTime created, int responseVersion) {
  }

  public record Goal(UUID id, String text) {
  }

  public record Design(TicketId id, Optional<String> design, List<Interview> rounds) {
  }

  public record Interview(long sequence, State state, Optional<TicketSubState> step,
                          List<Question> questions) {
    static Interview from(Round round) {
      return new Interview(round.header().sequence(), round.header().state(), round.header().step(),
          round.questions().stream().map(item -> new Question(EvidenceText.safe(item.question()),
              item.answer().map(EvidenceText::safe), item.comment().map(EvidenceText::safe)))
              .toList());
    }
  }

  public record Question(String question, Optional<String> answer, Optional<String> comment) {
  }

  public record Comments(TicketId id, List<Comment> comments) {
  }

  public record Comment(OffsetDateTime created, TicketStatus status,
                        Optional<TicketSubState> substate, String attribution, String content) {
  }
}
