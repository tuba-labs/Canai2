package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.time.ZoneId;
import java.util.EnumMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.settings.BoardHookSettings;
import org.tubalabs.canai.board.InvalidSetting;
import org.tubalabs.canai.board.hooks.BoardHookSettingsDbo;
import org.tubalabs.canai.board.hooks.BoardHookSettingsDbo.Hook;
import org.tubalabs.canai.board.hooks.TicketHook;
import org.tubalabs.canai.board.prompts.context.PromptPlaceholderHelp;

@Controller
@RequestMapping("/r/{id}/settings/hooks")
@RequiredArgsConstructor
@Slf4j
class BoardHookSettingsController {
  private final BoardBaseService boards;
  private final BoardHookSettings hooks;
  private final PromptPlaceholderHelp placeholders;

  @GetMapping
  ModelAndView settings(@PathVariable String id, HttpSession session) throws IOException {
    final BoardBaseDbo board = board(id);
    try {
      return page(board, session, hooks.load(board), HttpStatus.OK);
    } catch (final IOException e) {
      log.warn("Could not load stage hooks for board {}", id, e);
      return page(board, session, new BoardHookSettingsDbo(Map.of()),
          HttpStatus.INTERNAL_SERVER_ERROR).addObject("hookError", "Could not read stage hooks.")
          .addObject("hookReadFailed", true);
    }
  }

  @PostMapping
  ModelAndView save(@PathVariable String id, @RequestParam Map<String, String> submitted,
      HttpSession session, RedirectAttributes redirect) throws IOException {
    FormToken.require(session, submitted.getOrDefault("settingsToken", ""), "Reopen Stage hooks.");
    final BoardBaseDbo board = board(id);
    final Map<TicketHook, Hook> configured = new EnumMap<>(TicketHook.class);
    for (final TicketHook hook : TicketHook.values()) {
      final boolean enabled = "true".equals(submitted.get("enabled-" + hook.name()));
      final Hook value = new Hook(enabled, submitted.get("command-" + hook.name()));
      if (enabled || !value.command().isBlank()) {
        configured.put(hook, value);
      }
    }
    final BoardHookSettingsDbo saved = hooks.load(board);
    final DeploymentForm form = DeploymentForm.submitted(submitted, saved.deployment());
    final BoardHookSettingsDbo updated = saved.toBuilder().commands(configured)
        .testUrl(submitted.getOrDefault("testUrl", saved.testUrl()))
        .showOpenTest("true".equals(submitted.get("showOpenTest")))
        .hideDeployNow(!"true".equals(submitted.get("showDeployNow"))).build();
    try {
      hooks.save(board, updated.toBuilder().deployment(form.settings(saved.deployment())).build());
    } catch (final IllegalArgumentException e) {
      return page(board, session, updated, HttpStatus.BAD_REQUEST)
          .addObject("schedule", form).addObject("hookError", e.getMessage())
          .addObject("hookField", InvalidSetting.fieldOf(e).orElse(null));
    } catch (final IOException e) {
      log.warn("Could not save stage hooks for board {}", id, e);
      return page(board, session, updated, HttpStatus.INTERNAL_SERVER_ERROR)
          .addObject("schedule", form).addObject("hookError", "Could not save stage hooks.");
    }
    redirect.addFlashAttribute("hooksSaved", true);
    return new ModelAndView("redirect:/r/" + id + "/settings/hooks");
  }

  private BoardBaseDbo board(String id) throws IOException {
    return boards.find(id).orElseThrow(
        () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown board"));
  }

  private ModelAndView page(BoardBaseDbo board, HttpSession session, BoardHookSettingsDbo value,
      HttpStatus status) {
    return new ModelAndView("board/stage-hooks", status).addObject("board", board)
        .addObject("settingsToken", FormToken.forSession(session))
        .addObject("schedule", DeploymentForm.from(value.deployment()))
        .addObject("testUrl", value.testUrl()).addObject("showOpenTest", value.showOpenTest())
        .addObject("showDeployNow", !value.hideDeployNow())
        .addObject("serverZone", ZoneId.systemDefault().getId())
        .addObject("stages", TicketHook.values()).addObject("commands", value.commands())
        .addObject("placeholders", placeholders.forCommand());
  }
}
