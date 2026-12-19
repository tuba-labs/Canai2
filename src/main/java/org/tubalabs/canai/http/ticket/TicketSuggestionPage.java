package org.tubalabs.canai.http.ticket;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.stream.IntStream;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.ui.Model;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.ModelAndView;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.investigation.InvestigationManager;
import org.tubalabs.canai.app.investigation.InvestigationRoom;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.investigation.Conversation;
import org.tubalabs.canai.board.investigation.Conversation.Turn;
import org.tubalabs.canai.board.investigation.InvestigationConflict;
import org.tubalabs.canai.board.investigation.InvestigationPromotion;
import org.tubalabs.canai.board.investigation.PromotionDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.testablegoal.TicketGoalEdit;
import org.tubalabs.canai.http.ticket.TicketRegistrationPage.Choices;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Proposal;

@Component
@RequiredArgsConstructor
class TicketSuggestionPage {
  private final InvestigationManager investigations;
  private final TicketRegistrationPage page;

  ModelAndView open(BoardBaseDbo board, TicketSuggestionSource source, Optional<Boolean> ready,
      Optional<Boolean> skipDesign, Model model, HttpSession session) throws IOException {
    final Turn latest;
    try {
      latest = load(investigations.room(board, source.investigation()), source, model);
    } catch (final InvestigationConflict e) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, e.getMessage(), e);
    } catch (final NoSuchElementException | IllegalArgumentException e) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown suggestion", e);
    }
    final Optional<PromotionDbo> saved = latest.promotions().stream()
        .filter(item -> item.published() && item.number() == source.proposal()).findFirst();
    if (saved.isPresent()) {
      return new ModelAndView("redirect:/r/{id}/tickets/" + saved.get().ticketId());
    }
    final Choices choices = page.choices(board);
    final BoardSettingsDbo defaults = choices.defaults()
        .orElseGet(() -> BoardSettingsDbo.builder().build());
    final Proposal draft = latest.proposal(source.proposal());
    model.addAttribute("selectedFiles", draft.attachmentIds());
    model.addAttribute("goalRows", draft.proposedTestableGoals().stream()
        .map(text -> new TicketGoalEdit(Optional.empty(), text)).toList());
    final TicketRegistrationForm form = new TicketRegistrationForm(draft.title(), draft.text(), "",
        InvestigationPromotion.PRIORITY.name(),
        ready.orElse(defaults.markReadyByDefault()).toString(),
        skipDesign.orElse(defaults.skipDesignByDefault()).toString(),
        TicketEngineSelection.from(draft.designEngine().toChoice()),
        TicketEngineSelection.from(draft.implementationEngine().toChoice()), draft.categories(),
        List.of(), null);
    return page.render(board, session, form, choices, HttpStatus.OK);
  }

  InvestigationRoom restore(BoardBaseDbo board, TicketSuggestionSource source, Model model)
      throws IOException {
    final InvestigationRoom room = investigations.room(board, source.investigation());
    try {
      load(room, source, model);
      return room;
    } catch (final NoSuchElementException | IllegalArgumentException e) {
      throw new InvestigationConflict("Suggestion unavailable.", e);
    }
  }

  private Turn load(InvestigationRoom room, TicketSuggestionSource source, Model model)
      throws IOException {
    final Conversation chat = room.read();
    if (!source.revision().equals(chat.revision())
        && !chat.alreadyPublished(source.revision(), source.turn(), source.proposal())) {
      throw new InvestigationConflict("This investigation changed. Check the latest message.");
    }
    final Turn latest = chat.suggestions(source.turn());
    final Proposal draft = latest.proposal(source.proposal());
    if (!latest.pending().isEmpty()) {
      throw new InvestigationConflict("Resume Create tickets in the investigation first.");
    }
    final List<Integer> numbers = source.selected(draft.dependsOn());
    final List<Prerequisite> earlier = IntStream.range(1, source.proposal())
        .mapToObj(number -> new Prerequisite(number, latest.proposal(number).title(),
            numbers.contains(number), latest.promotions().stream()
                .filter(item -> item.published() && item.number() == number)
                .map(PromotionDbo::ticketId).findFirst().orElse(null))).toList();
    model.addAttribute("earlierProposals", earlier);
    model.addAttribute("suggestion", source);
    model.addAttribute("investigationFiles", chat.files().toList());
    model.addAttribute("requiredTickets", earlier.stream()
        .filter(item -> item.selected() && item.ticket() == null)
        .map(Prerequisite::title).toList());
    return latest;
  }

  record Prerequisite(int number, String title, boolean selected, TicketId ticket) {
  }
}
