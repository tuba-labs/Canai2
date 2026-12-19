package org.tubalabs.canai.http.ticket;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.app.ticket.advice.AdviceConversation;
import org.tubalabs.canai.app.ticket.advice.BlockerChat;
import org.tubalabs.canai.board.ticket.advice.AdviceSubject;
import org.tubalabs.canai.board.ticket.advice.BlockerMessageDbo;
import org.tubalabs.canai.board.ticket.evidence.EvidenceText;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;
import org.tubalabs.canai.http.FormToken;
import org.tubalabs.canai.http.markdown.MarkdownRenderer;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.HarnessProgress;

@RestController
@RequestMapping("/r/{id}/tickets/{ticket}/advice/{reference}")
@RequiredArgsConstructor
class TicketAdviceController {
  private final BoardBaseService boards;
  private final StartupChecks startup;
  private final BlockerChat chat;
  private final MarkdownRenderer markdown;

  @GetMapping
  ResponseEntity<Snapshot> read(@PathVariable("id") String id,
      @PathVariable("ticket") String ticket, @PathVariable("reference") UUID reference,
      @RequestParam("question") Optional<UUID> question) throws IOException {
    final AdviceSubject subject = new AdviceSubject(TicketController.parseTicketId(ticket),
        reference, question);
    return snapshot(chat.read(board(id), subject));
  }

  @PostMapping
  ResponseEntity<Snapshot> send(@PathVariable("id") String id,
      @PathVariable("ticket") String ticket, @PathVariable("reference") UUID reference,
      @RequestParam("question") Optional<UUID> question,
      @RequestParam("revision") String revision, @RequestParam("message") String message,
      @RequestParam(name = "ticketToken", defaultValue = "") String token, HttpSession session)
      throws IOException {
    FormToken.require(session, token, "Reload the ticket before asking for advice.");
    if (message.isBlank() || message.length() > 8000) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter up to 8000 characters.");
    }
    final AdviceSubject subject = new AdviceSubject(TicketController.parseTicketId(ticket),
        reference, question);
    return snapshot(chat.send(board(id), subject, revision, message));
  }

  private BoardBaseDbo board(String id) throws IOException {
    if (!startup.ready()) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
    }
    return boards.find(id).orElseThrow();
  }

  private ResponseEntity<Snapshot> snapshot(AdviceConversation chat) {
    final Optional<HarnessProgress> live = chat.live();
    final List<Message> history = chat.history().stream()
        .map(row -> message(row, live.isPresent() && row.equals(chat.history().getLast())))
        .toList();
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Snapshot(
        chat.revision(), history, live.isPresent(),
        live.map(HarnessProgress::message).map(EvidenceText::safe).orElse(""),
        live.filter(report -> report.percent().isPresent())
            .map(report -> report.percent().getAsInt()).orElse(null)));
  }

  private Message message(BlockerMessageDbo row, boolean running) {
    final String error = row.pending() && !running
        ? "Advice was interrupted. Send another message to continue." : row.error().orElse("");
    return new Message(row.message(), row.answer().map(markdown::render).orElse(""), error);
  }

  @ExceptionHandler(NoSuchElementException.class)
  ResponseEntity<Void> stale() {
    return ResponseEntity.status(HttpStatus.GONE).build();
  }

  @ExceptionHandler(BlockerChat.ConversationChanged.class)
  ResponseEntity<String> conflict() {
    return ResponseEntity.status(HttpStatus.CONFLICT)
        .body("Advice changed. Reload the conversation before sending another message.");
  }

  @ExceptionHandler(AgentException.class)
  ResponseEntity<String> engine() {
    return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
        .body("Advice unavailable. Check the board’s Design engine and try again.");
  }

  @ExceptionHandler({IOException.class, TicketStorageException.class})
  ResponseEntity<String> unavailable() {
    return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
        .body("Could not access advice. Check Problems and reload the conversation.");
  }

  record Snapshot(String revision, List<Message> history, boolean running, String status,
                  Integer percent) {
  }

  record Message(String message, String html, String error) {
  }
}
