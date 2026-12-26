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
import org.tubalabs.canai.board.investigation.InvestigationPromotion.Selection;
import org.tubalabs.canai.board.investigation.PromotionDbo;
import org.tubalabs.canai.board.investigation.TicketOrder;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.subtask.SubtaskList;
import org.tubalabs.canai.board.ticket.template.TicketTemplate;
import org.tubalabs.canai.board.ticket.template.TicketTemplateDbo;
import org.tubalabs.canai.board.ticket.testablegoal.TicketGoalEdit;
import org.tubalabs.canai.http.ticket.TicketRegistrationPage.Choices;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Proposal;

@Component
@RequiredArgsConstructor
class TicketSuggestionPage {
  private final InvestigationManager investigations;
  private final TicketRegistrationPage page;

  ModelAndView open(BoardBaseDbo board, TicketSuggestionSource source, Optional<Boolean> ready,
      Optional<Boolean> skipDesign, Optional<Boolean> aiTests, Model model, HttpSession session)
      throws IOException {
    final Choices choices = page.choices(board);
    final BoardSettingsDbo fallback = defaults(choices);
    final Turn latest;
    try {
      latest = load(investigations.room(board, source.investigation()), source, model, fallback)
          .turn();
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
    final BoardSettingsDbo defaults = latest.message().defaults(fallback);
    final Proposal draft = latest.proposal(source.proposal());
    model.addAttribute("selectedFiles", draft.attachmentIds());
    model.addAttribute("goalRows", draft.proposedTestableGoals().stream()
        .map(text -> new TicketGoalEdit(Optional.empty(), text)).toList());
    final Optional<TicketTemplateDbo> fields = latest.message().order().map(TicketOrder::template)
        .map(TicketTemplate::fields);
    final Optional<SubtaskList> list = draft.work().type() == TicketType.SEQUENTIAL
        ? Optional.of(SubtaskList.parse(draft.text())) : Optional.empty();
    final TicketRegistrationForm form = new TicketRegistrationForm(draft.title(),
        list.map(SubtaskList::instructions).orElse(draft.text()),
        fields.map(TicketTemplateDbo::branchSuffix).orElse(""),
        fields.map(TicketTemplateDbo::priority).orElse(InvestigationPromotion.PRIORITY).name(),
        fields.map(TicketTemplateDbo::color).orElse(""),
        ready.orElse(defaults.markReadyByDefault()).toString(),
        skipDesign.orElse(defaults.skipDesignByDefault()).toString(),
        aiTests.orElse(defaults.aiTestsByDefault()).toString(),
        TicketEngineSelection.from(draft.designEngine().toChoice()),
        TicketEngineSelection.from(draft.implementationEngine().toChoice()),
        choices.aliases().selection(draft.categories()),
        source.existingOr(draft.dependsOnTicketIds()), List.of(), null, draft.work().type().name(),
        draft.work().scope(), draft.work().resource(), list.map(SubtaskList::names).orElse(""));
    return page.render(board, session, form, choices, HttpStatus.OK);
  }

  private static BoardSettingsDbo defaults(Choices choices) {
    return choices.defaults().orElseGet(() -> BoardSettingsDbo.builder().build());
  }

  TicketSuggestionReview restore(BoardBaseDbo board, TicketSuggestionSource source, Model model,
      Choices choices) throws IOException {
    final InvestigationRoom room = investigations.room(board, source.investigation());
    try {
      return load(room, source, model, defaults(choices));
    } catch (final NoSuchElementException | IllegalArgumentException e) {
      throw new InvestigationConflict("Suggestion unavailable.", e);
    }
  }

  private TicketSuggestionReview load(InvestigationRoom room, TicketSuggestionSource source,
      Model model, BoardSettingsDbo defaults) throws IOException {
    final Conversation chat = room.read();
    if (!source.revision().equals(chat.revision())
        && !chat.sameSuggestions(source.revision(), source.turn())) {
      throw new InvestigationConflict("This investigation changed. Check the latest message.");
    }
    final Turn latest = chat.suggestions(source.turn());
    if (!latest.pending().isEmpty()) {
      throw new InvestigationConflict("Resume Create tickets in the investigation first.");
    }
    final TicketSuggestionReview review = TicketSuggestionReview.from(room, chat.revision(),
        latest, source, latest.message().defaults(defaults));
    final List<Prerequisite> earlier = IntStream.range(1, source.proposal())
        .filter(number -> !latest.rejected().contains(number))
        .mapToObj(number -> new Prerequisite(number, latest.proposal(number).title(),
            review.numbers().contains(number), latest.promotions().stream()
                .filter(item -> item.published() && item.number() == number)
                .map(PromotionDbo::ticketId).findFirst().orElse(null))).toList();
    model.addAttribute("earlierProposals", earlier);
    model.addAttribute("registeredProposals", earlier.stream().map(Prerequisite::ticket)
        .filter(java.util.Objects::nonNull).toList());
    model.addAttribute("reviewOptions", review.encoded());
    model.addAttribute("suggestion", source);
    model.addAttribute("investigationFiles", chat.files().toList());
    model.addAttribute("requiredTickets", review.required().stream()
        .map(Selection::number).toList());
    return review;
  }

  record Prerequisite(int number, String title, boolean selected, TicketId ticket) {
  }
}
