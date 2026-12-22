package org.tubalabs.canai.http.ticket;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.util.MultiValueMap;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Operation;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.app.ticket.rewrite.BoardTicketRewriter;
import org.tubalabs.canai.board.prompts.TicketRewriteDraft;
import org.tubalabs.canai.board.prompts.TicketRewriteInput;
import org.tubalabs.canai.board.ticket.TicketBranchName;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.attachments.AttachmentNames;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;
import org.tubalabs.canai.http.BoardOperationAccess;
import org.tubalabs.canai.http.FormToken;
import org.tubalabs.canai.http.OperationStream;
import org.tubalabs.canai.http.ticket.TicketRegistrationPage.Choices;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.HarnessProgress;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.prompts.contract.InvalidPromptReplyException;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;

@Controller
@RequiredArgsConstructor
@Slf4j
class TicketRewriteController {
  private final BoardBaseService boards;
  private final BoardTicketManager tickets;
  private final BoardTicketRewriter rewriter;
  private final TicketRegistrationPage page;
  private final HarnessRegistry harnesses;
  private final StartupChecks startup;
  private final BoardOperationAccess access;
  private final ObjectMapper json;
  private final RestartAdmission admission;

  @InitBinder("form")
  void fields(WebDataBinder binder) {
    binder.setDeclarativeBinding(true);
  }

  @PostMapping({"/r/{id}/tickets/rewrite", "/r/{id}/tickets/{ticketId}/rewrite"})
  ResponseEntity<?> rewrite(@PathVariable String id,
      @PathVariable(required = false) String ticketId,
      @ModelAttribute("form") TicketRegistrationForm form, BindingResult binding,
      @RequestParam MultiValueMap<String, String> fields,
      @RequestParam(defaultValue = "0") long version,
      @RequestParam(defaultValue = "") String childrenRevision,
      @RequestParam(defaultValue = "") String ticketToken, HttpSession session,
      @RequestHeader HttpHeaders headers, HttpServletRequest request, HttpServletResponse response)
      throws IOException {
    FormToken.require(session, ticketToken, "Reopen the ticket form.");
    if ("YOLO".equals(form.ticketType())) {
      access.require(request, boards.find(id).orElseThrow(
          () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown board")));
    }
    try (final Permit permit = admission.interactive(Operation.REWRITE)) {
      return prepare(id, ticketId, form, binding, fields, version, childrenRevision, session,
          headers, response);
    }
  }

  private ResponseEntity<?> prepare(String id, String ticketId, TicketRegistrationForm form,
      BindingResult binding, MultiValueMap<String, String> fields, long version,
      String childrenRevision, HttpSession session, HttpHeaders headers,
      HttpServletResponse response) throws IOException {
    if (!startup.ready()) {
      return error(HttpStatus.SERVICE_UNAVAILABLE, "Board setup is incomplete.");
    }
    final BoardBaseDbo board = boards.find(id).orElseThrow(
        () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown board"));
    final RewriteAction action;
    try {
      final TicketGitRepoStorage store = tickets.forBoard(board);
      final TicketId key = ticketId == null ? null : TicketController.parseTicketId(ticketId);
      final Optional<TicketDbo> current = key == null
          ? Optional.empty() : store.tickets().find(key)
              .filter(ticket -> ticket.type() != TicketType.RELEASE_CANDIDATE);
      if (key != null && current.isEmpty()) {
        return ResponseEntity.notFound().build();
      }
      final Choices choices = page.choices(board);
      final List<String> goals = fields.getOrDefault("goals", List.of()).stream()
          .filter(text -> !text.isBlank()).toList();
      if (form.title().isBlank() && form.description().isBlank() && goals.isEmpty()) {
        return error(HttpStatus.BAD_REQUEST, "Enter a title, description or goal to rewrite.");
      }
      final Optional<TicketDraft> draft = form.draft(binding, harnesses, choices.design(),
          choices.implementation(), current.map(TicketBranchName::suffix).orElse(""), true);
      if (binding.hasErrors()) {
        final FieldError field = binding.getFieldError();
        return error(HttpStatus.BAD_REQUEST, field == null ? "Check the ticket before rewriting."
            : "Check the " + field.getField() + " field before rewriting.");
      }
      final Set<UUID> retained = fields.getOrDefault("retainedAttachments", List.of()).stream()
          .map(TicketFields::uuid).collect(Collectors.toSet());
      final TicketRewriteInput input = new TicketRewriteInput(draft.orElseThrow(),
          form.categoryIds(), goals, uploads(fields), retained);
      if (key != null) {
        action = updates -> rewriter.suggest(board, key, version, childrenRevision, input, updates);
      } else {
        final TicketRewriteDraft pending = TicketRewriteDrafts.open(session, id, form.rewriteKey(),
            store.tickets()::newDraftId);
        action = updates -> rewriter.suggest(board, pending, input, updates);
      }
    } catch (final IllegalArgumentException e) {
      return error(HttpStatus.BAD_REQUEST, e.getMessage());
    } catch (final IOException | UncheckedIOException | TicketStorageException e) {
      return storageFailure(id, e);
    }

    if (headers.getAccept().stream().anyMatch(type -> type.getQualityValue() > 0
        && MediaType.APPLICATION_NDJSON.includes(type))) {
      new OperationStream(json, "Could not rewrite the ticket.").write(response, updates -> {
        final ResponseEntity<?> result = execute(id, action, updates);
        return result.getStatusCode() == HttpStatus.BAD_REQUEST
            ? error(HttpStatus.BAD_REQUEST, "Check the ticket before rewriting.") : result;
      });
      return null;
    }
    return execute(id, action, update -> {});
  }

  private ResponseEntity<?> execute(String id, RewriteAction action,
      Consumer<HarnessProgress> updates) {
    try {
      return ResponseEntity.ok(action.run(updates));
    } catch (final TicketOptimisticLockingException e) {
      return error(HttpStatus.CONFLICT, e.getMessage());
    } catch (final InvalidPromptReplyException e) {
      return error(HttpStatus.BAD_GATEWAY,
          "The design engine returned an invalid rewrite. Try rewriting again.");
    } catch (final AgentException e) {
      log.warn("Ticket rewrite failed on board {}", id, e);
      if (e.getCause() instanceof TimeoutException) {
        return error(HttpStatus.BAD_GATEWAY, "The rewrite timed out. Try again.");
      }
      return error(HttpStatus.BAD_GATEWAY,
          "The design engine could not complete the rewrite. Check Technicals and try again.");
    } catch (final IllegalArgumentException e) {
      return error(HttpStatus.BAD_REQUEST, e.getMessage());
    } catch (final IOException | UncheckedIOException | TicketStorageException e) {
      return storageFailure(id, e);
    }
  }

  private static ResponseEntity<String> storageFailure(String id, Exception e) {
    log.warn("Could not prepare or record the rewrite for board {}", id, e);
    return error(HttpStatus.INTERNAL_SERVER_ERROR, "Could not load or record the ticket rewrite.");
  }

  private interface RewriteAction {
    PromptReply.Rewrite run(Consumer<HarnessProgress> updates) throws IOException;
  }

  private static ResponseEntity<String> error(HttpStatus status, String message) {
    return ResponseEntity.status(status).contentType(MediaType.TEXT_PLAIN).body(message);
  }

  private static List<String> uploads(MultiValueMap<String, String> fields) {
    final List<String> ids = fields.getOrDefault("attachmentIds", List.of());
    final List<String> names = fields.getOrDefault("attachmentNames", List.of());
    if (!ids.isEmpty() && ids.size() != names.size()) {
      throw new IllegalArgumentException("Check the selected attachments before rewriting.");
    }
    final List<String> references = new ArrayList<>();
    for (int i = 0; i < names.size(); i++) {
      final String name = AttachmentNames.original(names.get(i));
      references.add(ids.isEmpty() ? name
          : "${attachment:" + TicketFields.uuid(ids.get(i)) + "} " + name);
    }
    return references;
  }
}
