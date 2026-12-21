package org.tubalabs.canai.app.report;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.app.report.ReportSnapshot.Article;
import org.tubalabs.canai.app.report.ReportSnapshot.Attempt;
import org.tubalabs.canai.app.report.ReportSnapshot.Details;
import org.tubalabs.canai.app.report.ReportSnapshot.Image;
import org.tubalabs.canai.app.report.ReportSnapshot.Iteration;
import org.tubalabs.canai.app.report.ReportSnapshot.Update;
import org.tubalabs.canai.app.report.ReportSnapshot.Video;
import org.tubalabs.canai.app.report.video.VideoLinks;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange.Response;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.board.ticket.report.ImplementationReport;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;

@Component
@RequiredArgsConstructor
class ReportAssembler {
  private final BoardPromptManager prompts;

  ReportSnapshot assemble(TicketGitRepoStorage store, ReportJournal journal, List<Path> entries,
      PublicationDbo publication, List<PublicationDbo> catalog, VideoLinks links)
      throws IOException {
    final TicketId id = publication.ticket();
    final Map<Integer, List<Update>> updates = new LinkedHashMap<>();
    final Map<Integer, UUID> exchanges = new LinkedHashMap<>();
    for (final Path path : entries) {
      final ReportEntryDbo entry = journal.entry(id, path);
      updates.computeIfAbsent(entry.iteration(), ignored -> new ArrayList<>())
          .add(journal.update(path, entry));
      exchanges.put(entry.iteration(), entry.exchange());
    }
    final List<Iteration> iterations = new ArrayList<>();
    for (final int number : updates.keySet()) {
      final UUID exchange = exchanges.get(number);
      final ImplementationReport report = report(store, id, number, exchange);
      final List<Image> images = report.images().stream().map(reference -> new Image(
          reference.alt(), store.reportImages().png(id, exchange, reference.file()))).toList();
      final Optional<Video> video = links.url(id, number, exchange)
          .flatMap(url -> report.video().map(caption -> new Video(url, caption)));
      iterations.add(new Iteration(number, report.paragraphs(), images,
          updates.get(number), video, report.excitement()));
    }
    final List<Article> index = new ArrayList<>();
    catalog.stream().filter(row -> !row.ticket().equals(id)).map(ReportAssembler::article)
        .forEach(index::add);
    final Article current = article(publication, iterations.getLast().excerpt());
    index.add(current);
    index.sort(Comparator.comparing(Article::published).reversed()
        .thenComparing(item -> item.ticket().value()));
    return new ReportSnapshot(publication.revision(), current, index, iterations,
        publication.details() ? Optional.of(details(store, id)) : Optional.empty(),
        publication.videos());
  }

  private static Article article(PublicationDbo row) {
    return article(row, row.preview().map(PublicationDbo.Preview::excerpt).orElse(""));
  }

  private static Article article(PublicationDbo row, String preview) {
    return new Article(row.ticket(), row.title(), row.published(), row.status(), row.path(),
        preview);
  }

  private ImplementationReport report(TicketGitRepoStorage store, TicketId id, int iteration,
      UUID exchange) throws IOException {
    store.tested(id, iteration).filter(item -> item.inputs().orElseThrow().tag().isEmpty())
        .flatMap(TicketMergeDbo::reportExchange).filter(exchange::equals).orElseThrow();
    final TicketPromptRequestDbo request = store.prompts().find(id, exchange)
        .filter(item -> item.type() == PromptType.IMPLEMENTATION
            || item.type() == PromptType.IMPLEMENTATION_RESUME).orElseThrow();
    final TicketPromptResponseDbo response = store.promptResponses().find(id, exchange)
        .filter(TicketPromptResponseDbo::successfullyCalled).orElseThrow();
    if (prompts.validateSaved(request, response.message()) instanceof PromptReply.Implementation
        implementation && implementation.report().isPresent()) {
      return implementation.report().orElseThrow();
    }
    throw new IOException("Missing public implementation report.");
  }

  private static Details details(TicketGitRepoStorage store, TicketId id) {
    final TicketMetadata ticket = store.metadata(id);
    final List<Attempt> runs = store.prompts().history(id).stream()
        .flatMap(item -> item.response().flatMap(Response::timing)
            .map(timing -> new Attempt(item.request().type(), timing)).stream()).toList();
    return new Details(ticket.created(), ticket.priority(), runs);
  }
}
