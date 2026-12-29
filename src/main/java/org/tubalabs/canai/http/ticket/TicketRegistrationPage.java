package org.tubalabs.canai.http.ticket;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.ModelAndView;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.CardColor;
import org.tubalabs.canai.board.memories.CategoryAliases;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.ticket.TicketBranchName;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryCategoryDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage.Children;
import org.tubalabs.canai.board.ticket.testablegoal.TicketGoalEdit;
import org.tubalabs.canai.http.FormToken;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.codex.CodexHarness;

@Component
@RequiredArgsConstructor
@Slf4j
class TicketRegistrationPage {
  private final BoardSettingsManager settings;
  private final BoardMemoryManager memories;
  private final HarnessRegistry harnesses;
  private final TicketDependencyFields dependencies;

  boolean yoloEnabled(BoardBaseDbo board) throws IOException {
    return settings.yolo(board).enabled();
  }

  Choices choices(BoardBaseDbo board) {
    return new Choices(defaults(board), categories(board), memories.aliases(board));
  }

  ModelAndView existing(BoardBaseDbo board, HttpSession session, TicketDbo ticket,
      Children children, TicketGitRepoStorage store) throws IOException {
    final List<String> selected = children.categories().stream()
        .map(TicketMemoryCategoryDbo::categoryId).toList();
    final List<String> see = SeeFields.selected(store, ticket.id());
    return render(board, session, TicketRegistrationForm.from(ticket, selected,
        children.dependsOn(), ticket.type() == TicketType.SEQUENTIAL
            && ticket.status() == TicketStatus.TODO ? store.subtasks().names(ticket.id()) : "")
            .toBuilder().see(see).build(),
        new Choices(defaults(board), memories.displayCategories(board), memories.aliases(board))
            .withCategories(selected), HttpStatus.OK, ticket.metadata(), store)
        .addObject("originalSee", see)
        .addObject("editorTicket", ticket)
        .addObject("editorVersion", ticket.version())
        .addObject("childrenRevision", children.revision())
        .addObject("savedAttachments", children.attachments())
        .addObject("goalRows", children.goals().stream()
            .map(goal -> new TicketGoalEdit(Optional.of(goal.id()), goal.text())).toList());
  }

  ModelAndView render(BoardBaseDbo board, HttpSession session, TicketRegistrationForm form,
      Choices choices, HttpStatus status) {
    return render(board, session, form, choices, status, null, null);
  }

  private ModelAndView render(BoardBaseDbo board, HttpSession session, TicketRegistrationForm form,
      Choices choices, HttpStatus status, TicketMetadata owner, TicketGitRepoStorage store) {
    final ModelAndView view = new ModelAndView("board/ticket/register", status);
    return fields(dependencies.render(view, board, form, owner, store),
        board, session, form, choices);
  }

  ModelAndView fields(ModelAndView view, BoardBaseDbo board, HttpSession session,
      TicketRegistrationForm form, Choices choices) {
    try {
      view.addObject("yolo", settings.yolo(board));
    } catch (final IOException error) {
      log.warn("YOLO settings unavailable for {}", board.id(), error);
    }
    return view
        .addObject("board", board)
        .addObject("form", form)
        .addObject("yoloExecution", "YOLO".equals(form.ticketType()))
        .addObject("windowsJobs", CodexHarness.usesWindowsJobs())
        .addObject("discoveryKey", java.util.UUID.randomUUID())
        .addObject("ticketToken", FormToken.forSession(session))
        .addObject("titleMaxLength", TicketFields.TITLE_MAX_LENGTH)
        .addObject("branchNamespace", TicketBranchName.NAMESPACE)
        .addObject("branchSuffixPattern", TicketBranchName.SUFFIX.pattern())
        .addObject("branchSuffixMaxLength", TicketBranchName.MAX_SUFFIX_LENGTH)
        .addObject("priorities", TicketPriority.values())
          .addObject("cardColors", CardColor.values())
        .addObject("harnesses", harnesses.all())
        .addObject("modelsByHarness", harnesses.modelsByHarness())
        .addObject("engineDefaultsUnavailable", choices.defaults().isEmpty())
        .addObject("categoryMaxLength", MemoryCategoryName.MAX_LENGTH)
        .addObject("categories", choices.categories().orElse(form.categoryIds()))
        .addObject("categoriesUnavailable", choices.categories().isEmpty());
  }

  Optional<BoardSettingsDbo> defaults(BoardBaseDbo board) {
    try {
      return Optional.of(settings.loadTicketDefaults(board));
    } catch (final IOException | IllegalStateException e) {
      log.warn("Could not load engine defaults for board {}", board.id(), e);
      return Optional.empty();
    }
  }

  private Optional<List<String>> categories(BoardBaseDbo board) {
    try {
      return Optional.of(memories.forBoard(board).listCategories());
    } catch (final IOException | UncheckedIOException e) {
      log.warn("Could not load knowledge categories for board {}", board.id(), e);
      return Optional.empty();
    }
  }

  record Choices(Optional<BoardSettingsDbo> defaults, Optional<List<String>> categories,
                 CategoryAliases aliases) {
    Choices withCategories(List<String> previous) {
      return new Choices(defaults, categories.map(available ->
          Stream.concat(available.stream(), previous.stream()).distinct().sorted().toList()),
          aliases);
    }

    Optional<EngineChoice> design() {
      return defaults.flatMap(BoardSettingsDbo::suggestedDesignEngine);
    }

    Optional<EngineChoice> implementation() {
      return defaults.flatMap(BoardSettingsDbo::suggestedImplementationEngine);
    }
  }
}
