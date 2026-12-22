package org.tubalabs.canai.app.report;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.report.PublicationDbo.Preview;
import org.tubalabs.canai.app.report.ReportPublished.Type;
import org.tubalabs.canai.app.report.ReportSnapshot.Iteration;
import org.tubalabs.canai.app.report.video.VideoLinks;
import org.tubalabs.canai.app.restart.OwnershipAcquired;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.app.settings.BlogSettingsDbo;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.integration.notification.BlogPost;

/** Coalesce closely spaced edits into one push while retaining every result in the article. */
@Service
@RequiredArgsConstructor
class ReportDelivery {
  private final BoardTicketManager tickets;
  private final BoardSettingsManager settings;
  private final ReportAssembler assembler;
  private final ReportPublisher publisher;
  private final ApplicationEventPublisher events;
  private final RestartAdmission admission;
  private final Map<BoardBaseDbo, Delivered> delivered = new ConcurrentHashMap<>();

  private record Delivered(UUID testing, VideoLinks links, List<Path> dreams,
                           Optional<String> separate) {
  }

  @EventListener(OwnershipAcquired.class)
  void reset() {
    delivered.clear();
  }

  void reset(BoardBaseDbo board) {
    delivered.remove(board);
  }

  enum Result {
    UNCHANGED, CHECKED, BUILD_ACCEPTED
  }

  Result deliver(BoardBaseDbo board) throws IOException {
    if (!settings.boardOverrides(board).publishBlog()) {
      reset(board);
      return Result.UNCHANGED;
    }
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final Delivered last = delivered.get(board);
    final VideoLinks links = VideoLinks.read(store.checkout(), board,
        last == null ? new VideoLinks(Map.of()) : last.links());
    final BlogSettingsDbo blog = settings.blog(board);
    final Optional<String> separate = blog.separateRepository();
    final DreamLog dreams = new DreamLog(BlogLocation.directory(store.checkout(), board), true,
        separate);
    final Delivered revision = new Delivered(store.testingRevision(), links, dreams.entries(),
        separate);
    if (revision.equals(last)) {
      return Result.UNCHANGED;
    }
    final ReportJournal journal = new ReportJournal(store.checkout(), board, separate);
    final List<PublicationDbo> catalog = new ArrayList<>();
    final Set<TicketId> excluded = new HashSet<>();
    for (final PublicationDbo article : journal.published()) {
      if (article.separateRepository().equals(separate)) {
        catalog.add(article);
      } else {
        excluded.add(article.ticket());
      }
    }
    recover(board, journal, catalog);
    if (!revision.dreams().isEmpty()) {
      publisher.dreams(board, catalog);
    } else if (last == null) {
      publisher.initialize(board, !catalog.isEmpty());
    }
    try {
      if (!publishChanges(board, store, journal, catalog, links, excluded, blog)) {
        return Result.UNCHANGED;
      }
    } catch (final IOException | RuntimeException failure) {
      // A later ticket can fail after an earlier push was confirmed.
      try {
        publisher.requestBuild(board);
      } catch (final IOException | RuntimeException buildFailure) {
        failure.addSuppressed(buildFailure);
      }
      throw failure;
    }
    final boolean accepted = publisher.requestBuild(board);
    delivered.put(board, revision);
    return accepted ? Result.BUILD_ACCEPTED : Result.CHECKED;
  }

  private boolean publishChanges(BoardBaseDbo board, TicketGitRepoStorage store,
      ReportJournal journal, List<PublicationDbo> catalog, VideoLinks links, Set<TicketId> excluded,
      BlogSettingsDbo blog) throws IOException {
    for (final TicketId ticket : journal.tickets()) {
      if (excluded.contains(ticket)) {
        continue;
      }
      final Optional<PublicationDbo> previous = catalog.stream()
          .filter(item -> item.ticket().equals(ticket)).findFirst();
      final List<Path> entries = journal.entries(ticket);
      final Optional<UUID> videos = links.version(ticket);
      final int published = previous.map(PublicationDbo::revision).orElse(0);
      if (entries.isEmpty() || entries.size() < published || entries.size() == published
          && previous.flatMap(PublicationDbo::videos).equals(videos)) {
        continue;
      }
      final Optional<Permit> article = admission.reconciliation();
      if (article.isEmpty()) {
        return false;
      }
      try (final Permit permit = article.orElseThrow()) {
        final BoardSettingsDbo current = settings.boardOverrides(board);
        if (!current.publishBlog()) {
          return false;
        }
        final ReportEntryDbo entry = journal.entry(ticket, entries.getLast());
        final PublicationDbo next = new PublicationDbo(ticket, entry.revision(), entry.title(),
            entry.status(), previous.map(PublicationDbo::published)
                .orElseGet(() -> OffsetDateTime.now(ZoneOffset.UTC)),
            previous.map(PublicationDbo::details).orElse(current.includeBlogDetails()),
            Optional.empty(), videos, previous.isPresent() ? previous.get().monthly()
                : Optional.of(blog.integrated()), blog.separateRepository());
        final ReportSnapshot snapshot = store.readSnapshot(ticket,
            () -> assembler.assemble(store, journal, entries, next, catalog, links));
        final PublicationDbo attempt = preview(board.id(), next, snapshot.iterations().getLast());
        journal.attempting(attempt);
        confirm(board, journal, catalog, attempt, entry, publisher.publish(board, snapshot));
      }
    }
    return true;
  }

  private static PublicationDbo preview(String board, PublicationDbo row, Iteration iteration) {
    final String excerpt = iteration.excerpt();
    final BlogPost post = new BlogPost(board, String.join("\n\n", iteration.paragraphs()),
        iteration.video().map(video -> URI.create(video.url())),
        row.folder() + row.ticket() + "-" + iteration.number() + "-", iteration.images().size(),
        BlogScreenshots.digest(iteration.images().stream().map(ReportSnapshot.Image::png)),
        iteration.excitement());
    final Preview preview = new Preview(excerpt, !iteration.images().isEmpty(), Optional.of(post));
    return row.toBuilder().preview(Optional.of(preview)).build();
  }

  void recover(BoardBaseDbo board, ReportJournal journal, List<PublicationDbo> catalog)
      throws IOException {
    final Optional<PublicationDbo> attempt = journal.attempt();
    if (attempt.isEmpty()) {
      return;
    }
    final PublicationDbo row = attempt.orElseThrow();
    if (!catalog.contains(row)) {
      final Optional<URI> url = publisher.recover(board, row);
      if (url.isPresent()) {
        final Path path = journal.entries(row.ticket()).get(row.revision() - 1);
        confirm(board, journal, catalog, row, journal.entry(row.ticket(), path), url.get());
        return;
      }
    }
    journal.clearAttempt();
  }

  private void confirm(BoardBaseDbo board, ReportJournal journal, List<PublicationDbo> catalog,
      PublicationDbo next, ReportEntryDbo entry, URI url) throws IOException {
    final Optional<PublicationDbo> previous = catalog.stream()
        .filter(row -> row.ticket().equals(next.ticket())).findFirst();
    journal.receipts().record(previous, next, url);
    if (previous.filter(row -> row.revision() == next.revision()).isPresent()) {
      journal.confirm(next);
      journal.clearAttempt();
      catalog.remove(previous.get());
      catalog.add(next);
      return;
    }
    final int priorIteration = previous.isEmpty() ? 0 : journal.entry(next.ticket(),
        journal.entries(next.ticket()).get(previous.get().revision() - 1)).iteration();
    final Optional<URI> image = next.preview().filter(Preview::screenshot).isPresent()
        ? Optional.of(url.resolve(next.ticket() + "-" + entry.iteration() + "-0.png"))
        : Optional.empty();
    final ReportPublished event = new ReportPublished(
        previous.isPresent() ? Type.REPUBLISHED : Type.PUBLISHED, board.id(), next.ticket(),
        url, entry.revision(), entry.iteration(), entry.status(), entry.at(), next.title(),
        next.preview().map(Preview::excerpt).orElse(""), image,
        previous.map(PublicationDbo::status), priorIteration,
        next.preview().flatMap(Preview::post));
    journal.confirm(next, event);
    journal.clearAttempt();
    previous.ifPresent(catalog::remove);
    catalog.add(next);
    events.publishEvent(event);
  }
}
