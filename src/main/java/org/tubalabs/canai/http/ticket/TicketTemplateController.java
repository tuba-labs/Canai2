package org.tubalabs.canai.http.ticket;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.ModelAndView;
import org.tubalabs.canai.app.board.data.TicketTemplates;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.template.InvalidTemplateField;
import org.tubalabs.canai.board.ticket.template.StarterTemplate;
import org.tubalabs.canai.board.ticket.template.TemplateText;
import org.tubalabs.canai.board.ticket.template.TicketTemplate;
import org.tubalabs.canai.board.ticket.template.TicketTemplateDbo;
import org.tubalabs.canai.board.ticket.testablegoal.TicketGoalEdit;
import org.tubalabs.canai.http.FormToken;
import org.tubalabs.canai.http.ticket.TicketRegistrationPage.Choices;
import org.tubalabs.canai.integration.ai.HarnessRegistry;

@Controller
@RequestMapping("/r/{id}/ticket-templates")
@RequiredArgsConstructor
class TicketTemplateController {
  private final BoardBaseService boards;
  private final TicketTemplates templates;
  private final TicketRegistrationPage page;
  private final HarnessRegistry harnesses;

  @InitBinder("form")
  void binding(WebDataBinder binder) {
    binder.setDeclarativeBinding(true);
  }

  @ModelAttribute("board")
  BoardBaseDbo board(@PathVariable String id) throws IOException {
    return boards.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
  }

  @GetMapping
  ModelAndView edit(@ModelAttribute("board") BoardBaseDbo board,
      @RequestParam Optional<UUID> template, HttpSession session) throws IOException {
    final Choices choices = page.choices(board);
    if (template.isEmpty()) {
      return editor(board, session, choices, TicketRegistrationForm.empty(choices),
          "", null, null, List.of(), List.of());
    }
    final TicketTemplate saved;
    try {
      saved = templates.load(board, template.get());
    } catch (final IllegalArgumentException missing) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, missing.getMessage(), missing);
    }
    final TicketRegistrationForm form = TemplateFields.apply(saved, TemplateText.from(saved),
        choices);
    return editor(board, session, choices, form,
        saved.fields().name(), saved.fields().id(), saved.fields().revision(),
        TemplateFields.from(saved.fields()).included(), saved.goals());
  }

  @PostMapping("/install")
  String install(@ModelAttribute("board") BoardBaseDbo board, @RequestParam StarterTemplate starter,
      @RequestParam String ticketToken, HttpSession session) throws IOException {
    FormToken.require(session, ticketToken, "Reopen Ticket templates.");
    final TicketTemplate template = starter.create();
    try {
      templates.save(board, template, Optional.empty());
    } catch (final IllegalArgumentException conflict) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, conflict.getMessage(), conflict);
    }
    return "redirect:/r/{id}/ticket-templates?template=" + template.fields().id();
  }

  @PostMapping
  ModelAndView save(@ModelAttribute("board") BoardBaseDbo board,
      @ModelAttribute("form") TicketRegistrationForm form, BindingResult binding,
      @RequestParam Optional<UUID> template, @RequestParam Optional<UUID> revision,
      @RequestParam String templateName, @RequestParam(defaultValue = "") List<String> included,
      @RequestParam String ticketToken, HttpSession session, HttpServletRequest request)
      throws IOException {
    FormToken.require(session, ticketToken, "Reopen the template.");
    final Choices choices = page.choices(board);
    final List<String> goals = TicketRegistrationChildren.goals(
        request.getParameterValues("goals"), null).stream().map(TicketGoalEdit::text).toList();
    try {
      final TicketTemplate saved = new TemplateFields(included).read(
          template.orElseGet(UUID::randomUUID), templateName, form, goals, choices, harnesses,
          binding);
      if (binding.hasErrors() || template.isPresent() != revision.isPresent()) {
        throw new IllegalArgumentException("Check your template fields.");
      }
      if (saved.fields().ticketType() == TicketType.YOLO && !page.yoloEnabled(board)) {
        throw new InvalidTemplateField("ticketType", "YOLO is disabled on this board.");
      }
      templates.save(board, saved, revision);
      return new ModelAndView("redirect:/r/{id}/ticket-templates?template=" + saved.fields().id());
    } catch (final IllegalArgumentException invalid) {
      final ModelAndView view = editor(board, session, choices, form, templateName,
          template.orElse(null), revision.orElse(null), included, goals);
      view.setStatus(HttpStatus.BAD_REQUEST);
      if (invalid instanceof InvalidTemplateField error) {
        view.addObject("templateField", error.getField());
      }
      return view.addObject("templateError", invalid.getMessage());
    }
  }

  @PostMapping("/delete")
  String delete(@ModelAttribute("board") BoardBaseDbo board, @RequestParam UUID template,
      @RequestParam UUID revision, @RequestParam String ticketToken, HttpSession session)
      throws IOException {
    FormToken.require(session, ticketToken, "Reopen the template.");
    try {
      templates.delete(board, template, revision);
    } catch (final IllegalArgumentException stale) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, stale.getMessage(), stale);
    }
    return "redirect:/r/{id}/ticket-templates";
  }

  private ModelAndView editor(BoardBaseDbo board, HttpSession session, Choices choices,
      TicketRegistrationForm form, String name, UUID id, UUID revision, List<String> included,
      List<String> goals) throws IOException {
    final ModelAndView view = page.fields(new ModelAndView("board/ticket/templates"),
        board, session, form, choices);
    final List<TicketTemplateDbo> saved = templates.list(board);
    final List<String> names = saved.stream().map(TicketTemplateDbo::name).toList();
    return view.addObject("ticketTemplates", saved)
        .addObject("starters", List.of(StarterTemplate.values()).stream()
            .filter(item -> names.stream().noneMatch(item.getLabel()::equalsIgnoreCase)).toList())
        .addObject("templateName", name).addObject("templateId", id)
        .addObject("revision", revision).addObject("included", included)
        .addObject("goals", goals);
  }
}
