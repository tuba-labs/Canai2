package org.tubalabs.canai.http;

import java.io.IOException;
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
    try {
      page.addObject("appPromptUpdate", !app.updates().isEmpty());
    } catch (final IOException e) {
      log.warn("Could not check app prompts for updates", e);
    }
    if (page.getModel().get("board") instanceof BoardBaseDbo board) {
      try {
        final boolean hasUpdates = !boards.forBoard(board).templates().updates().isEmpty();
        page.addObject("boardPromptUpdate", hasUpdates);
      } catch (final IOException e) {
        log.warn("Could not check prompts for board {}", board.id(), e);
      }
    }
  }
}
