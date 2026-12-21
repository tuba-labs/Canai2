package org.tubalabs.canai.app.dream;

import java.io.IOException;
import java.time.Instant;
import java.util.Optional;
import org.tubalabs.canai.app.dream.DreamReviewDbo.State;
import org.tubalabs.canai.app.report.DreamLog;
import org.tubalabs.canai.app.report.DreamPostDbo;
import org.tubalabs.canai.board.knowledge.DreamFinding;
import org.tubalabs.canai.board.memories.DreamCatalog;

/** Persist intent before a catalog mutation and the result before emitting its receipt. */
record DreamDecisions(DreamJournal journal, DreamCatalog catalog, DreamLog log) {
  void decide(DreamReviewDbo review, boolean accept) throws IOException {
    decide(review, accept, Optional.empty());
  }

  void decide(DreamReviewDbo review, boolean accept, Optional<String> summary) throws IOException {
    if (review.state() == State.REGRESSION && !accept) {
      journal.save(decide(review, State.DISMISSED));
    } else if (review.state() != State.PENDING) {
      throw new IllegalStateException("This finding is no longer awaiting a decision.");
    } else if (accept) {
      final Optional<String> wording = summary.map(String::strip);
      if (wording.isPresent() && (!log.enabled() || wording.get().isBlank()
          || wording.get().length() > 240 || wording.get().lines().count() != 1)) {
        throw new IllegalArgumentException(
            "Enable blog publishing and enter a public summary of 1–240 characters on one line.");
      }
      apply(decide(review, State.APPROVING).toBuilder().publicSummary(wording).build(), false);
    } else {
      journal.save(decide(review, State.REJECTED));
    }
  }

  void finish(DreamRunDbo run, boolean automatic) throws IOException {
    final boolean complete = journal.complete(run.id());
    for (final DreamReviewDbo review : journal.reviews(run.id())) {
      if (review.state() == State.LOGGING) {
        log(review);
      } else if (review.unfinished()) {
        apply(review, true);
      } else if (!complete && automatic && run.discovery().isEmpty()
          && review.state() == State.PENDING
          && review.finding().eligible()) {
        apply(decide(review, State.AUTOMATING), false);
      }
    }
    if (!complete) {
      journal.finish(run.id());
    }
  }

  private void apply(DreamReviewDbo intent, boolean recovery) throws IOException {
    final boolean automatic = intent.state() == State.AUTOMATING;
    final DreamFinding item = intent.finding();
    if (item.action() == DreamFinding.Action.REGRESSION || automatic && !item.eligible()) {
      throw new IllegalStateException("Protected finding.");
    }
    final boolean applied = catalog.apply(item, intent.id(), intent.expected(), intent.retained(),
        recovery, journal.run(intent.run()).discovery().isPresent(), () -> journal.save(intent));
    if (!applied) {
      journal.save(intent.transition(State.STALE));
    } else if (automatic || intent.publicSummary().isPresent()) {
      final DreamReviewDbo logging = intent.transition(State.LOGGING);
      journal.save(logging);
      log(logging);
    } else {
      journal.save(intent.transition(State.ACCEPTED));
    }
  }

  private void log(DreamReviewDbo review) throws IOException {
    final DreamFinding item = review.finding();
    log.append(new DreamPostDbo(review.id(), review.decided().orElseThrow(), item.action(),
        item.kind(), review.publicSummary()));
    journal.save(review.transition(review.publicSummary().isPresent()
        ? State.ACCEPTED : State.AUTOMATIC));
  }

  private static DreamReviewDbo decide(DreamReviewDbo review, State state) {
    return review.toBuilder().state(state).decided(Optional.of(Instant.now())).build();
  }
}
