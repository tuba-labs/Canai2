package org.tubalabs.canai.http;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.ModelAndView;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.prompts.AppPromptService;
import org.tubalabs.canai.app.prompts.BoardPromptManager;

@Component
@RequiredArgsConstructor
@Slf4j
class PromptUpdateNotices {
  private final AppPromptService app;
  private final BoardPromptManager boards;

  void addTo(ModelAndView page) {
    page.addAllObjects(check((BoardBaseDbo) page.getModel().get("board")));
  }

  Map<String, Boolean> check(BoardBaseDbo board) {
    final Map<String, Boolean> notices = new HashMap<>();
    try {
      notices.put("appPromptUpdate", !app.updates().isEmpty());
    } catch (final IOException e) {
      log.warn("Could not check app prompts for updates", e);
    }
    if (board != null) {
      try {
        final boolean hasUpdates = !boards.forBoard(board).templates().updates().isEmpty();
        notices.put("boardPromptUpdate", hasUpdates);
      } catch (final IOException e) {
        log.warn("Could not check prompts for board {}", board.id(), e);
      }
    }
    return Map.copyOf(notices);
  }
}
