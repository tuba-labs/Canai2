package org.tubalabs.canai.http.ticket;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.security.Principal;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.tubalabs.canai.app.board.activity.BoardActivity;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.app.ticket.execution.TicketSteering;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentDbo;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentTarget;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.board.ticket.comments.TicketCommentDbo;
import org.tubalabs.canai.board.ticket.comments.TicketCommentDbo.Steering;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.http.FormToken;
import org.tubalabs.canai.http.markdown.MarkdownRenderer;
import org.tubalabs.canai.integration.ai.HarnessSteering.Delivery;

@RestController
@RequestMapping("/r/{id}/tickets/{ticketId}/conversation")
@RequiredArgsConstructor
class TicketConversationController {
  private final BoardBaseService boards;
  private final BoardTicketManager tickets;
  private final StartupChecks startup;
  private final TicketSteering steering;
  private final BoardActivity activity;
  private final MarkdownRenderer markdown;

  record File(UUID id, String name) {}

  record Entry(UUID id, String author, boolean assistant, String text, String html,
               String details, List<File> attachments) {}

  record View(long version, boolean running, UUID exchange, String stage,
              UUID revision, List<Entry> messages) {}

  record Receipt(String delivery, String error) {}

  @GetMapping
  View read(@PathVariable String id, @PathVariable String ticketId,
      @RequestParam(required = false) UUID known, @RequestParam boolean history) throws IOException {
    final TicketGitRepoStorage store = store(id);
    final TicketId key = TicketController.parseTicketId(ticketId);
    return store.readSnapshot(key, () -> {
      final TicketMetadata ticket = store.metadata(key);
      final boolean running = !store.humanCommentsAllowed(key);
      final Optional<Steering> target = steering.listening(id, key).filter(value -> running);
      final UUID revision = store.displayRevision(key);
      final String stage = target.map(Steering::label).orElseGet(() ->
          ticket.ticketSubState().map(step -> step.name()).orElse(""));
      return new View(ticket.version(), running, target.map(Steering::exchange).orElse(null),
          stage, revision, !history || revision.equals(known) ? null : messages(store, key));
    });
  }

  private List<Entry> messages(TicketGitRepoStorage store, TicketId key) {
    final List<TicketAttachmentDbo> files = store.attachments().list(key);
    return store.comments().list(key).stream().map(comment -> {
      final List<File> uploads = files.stream()
          .filter(file -> file.target().filter(TicketAttachmentTarget.comment(comment.id())::equals)
              .isPresent())
          .map(file -> new File(file.id(), file.originalFilename())).toList();
      return new Entry(comment.id(), comment.userId(), comment.assistant(), comment.content(),
          markdown.render(comment.content()), details(comment), uploads);
    }).toList();
  }

  private static String details(TicketCommentDbo comment) {
    return comment.created().format(DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm"))
        + comment.steering().map(target -> " · " + target.label()
        + (comment.assistant() ? " · Reply" : " · Delivered to AI")).orElse("");
  }

  @PostMapping
  Receipt send(@PathVariable String id, @PathVariable String ticketId,
      @RequestParam long version, @RequestParam UUID submission,
      @RequestParam(required = false) UUID exchange,
      @RequestParam(defaultValue = "") String comment,
      @RequestParam(required = false) List<MultipartFile> attachments,
      @RequestParam(required = false) String[] attachmentIds,
      @RequestParam(defaultValue = "") String ticketToken, HttpSession session, Principal user)
      throws IOException {
    FormToken.require(session, ticketToken, "Reload the ticket before commenting.");
    final TicketGitRepoStorage store = store(id);
    final TicketId key = TicketController.parseTicketId(ticketId);
    final String author = user == null ? "Local user" : user.getName();
    try {
      final List<TicketAttachmentUpload> files =
          TicketRegistrationChildren.uploads(attachments, attachmentIds);
      if (comment.isBlank() && files.isEmpty()) {
        return new Receipt("REJECTED", "Enter a message or choose a file.");
      }
      if (exchange == null) {
        store.addHumanComment(key, version, author, comment, files);
        activity.written(id);
        return new Receipt("SAVED", "");
      }
      final Delivery result = steering.send(id, key, exchange, submission, author, comment, files);
      if (result == Delivery.ACCEPTED) {
        activity.written(id);
      }
      return new Receipt(result.name(), "");
    } catch (final TicketOptimisticLockingException stale) {
      return new Receipt("REJECTED", "The ticket changed. Review the conversation before posting.");
    } catch (final IllegalArgumentException invalid) {
      return new Receipt("REJECTED", invalid.getMessage());
    }
  }

  private TicketGitRepoStorage store(String id) throws IOException {
    if (!startup.ready()) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
    }
    return tickets.forBoard(boards.find(id).orElseThrow(
        () -> new ResponseStatusException(HttpStatus.NOT_FOUND)));
  }
}
