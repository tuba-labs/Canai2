package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.notification.settings.BotConnections;
import org.tubalabs.canai.app.notification.settings.BotConnections.View;
import org.tubalabs.canai.app.notification.settings.NotificationSettings;

@Controller
@RequestMapping("/r/{id}/settings/notifications/bots")
@RequiredArgsConstructor
final class BotConnectionController {
  private static final String STORAGE = "Check the board’s private bot and destination storage.";
  private final BoardBaseService boards;
  private final BotConnections bots;
  private final NotificationSettings settings;

  @GetMapping
  ModelAndView open(@PathVariable String id, @RequestParam Optional<UUID> edit,
      HttpSession session) throws IOException {
    final ModelAndView page = new ModelAndView("bot-connections")
        .addObject("board", board(id)).addObject("settingsToken", FormToken.forSession(session));
    try {
      final List<View> connections = bots.list(id);
      final Optional<View> selected = connections.stream()
          .filter(bot -> edit.filter(bot.id()::equals).isPresent()).findFirst();
      if (edit.isPresent() && selected.isEmpty()) {
        throw new ResponseStatusException(HttpStatus.NOT_FOUND);
      }
      return page.addObject("connections", connections).addObject("selected", selected.orElse(null))
          .addObject("linked", settings.list(id).stream()
              .filter(view -> edit.isPresent() && view.botConnection().equals(edit))
              .map(NotificationSettings.View::destination).toList());
    } catch (final IOException failure) {
      return page.addObject("readFailed", true).addObject("botError", STORAGE);
    }
  }

  @PostMapping
  ModelAndView apply(@PathVariable String id, @RequestParam(defaultValue = "") String settingsToken,
      @RequestParam Optional<UUID> connection, @RequestParam Optional<UUID> revision,
      @RequestParam Action choice, @RequestParam(defaultValue = "") String provider,
      @RequestParam(defaultValue = "") String name,
      @RequestParam(defaultValue = "") String botToken,
      @RequestParam(defaultValue = "false") boolean confirm, HttpSession session,
      @RequestHeader(name = "X-Canai-Form", defaultValue = "") String guarded,
      RedirectAttributes redirect) throws IOException {
    FormToken.require(session, settingsToken, "Reopen bot connections.");
    board(id);
    try {
      if (choice == Action.SAVE) {
        bots.save(id, connection, revision, provider, name, botToken);
        redirect.addFlashAttribute("botNotice", connection.isPresent()
            ? "Connection saved for all linked destinations."
            : "Bot verified. Select it when you add or edit a destination.");
      } else if (confirm && connection.isPresent() && revision.isPresent()) {
        settings.removeBot(id, connection.get(), revision.get());
        redirect.addFlashAttribute("botNotice", "Connection removed from this board.");
        return new ModelAndView("redirect:/r/{id}/settings/notifications/bots");
      } else {
        throw new IllegalArgumentException("Select a saved connection and confirm removal.");
      }
    } catch (final IllegalArgumentException invalid) {
      if ("1".equals(guarded)) {
        return IntegrationError.invalid(invalid);
      }
      redirect.addFlashAttribute("botError", invalid.getMessage());
    } catch (final IOException failure) {
      if ("1".equals(guarded)) {
        return IntegrationError.storage(STORAGE);
      }
      redirect.addFlashAttribute("botError", STORAGE);
    }
    connection.ifPresent(key -> redirect.addAttribute("edit", key));
    return new ModelAndView("redirect:/r/{id}/settings/notifications/bots");
  }

  private BoardBaseDbo board(String id) throws IOException {
    return boards.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
  }

  private enum Action {
    SAVE, REMOVE
  }
}
