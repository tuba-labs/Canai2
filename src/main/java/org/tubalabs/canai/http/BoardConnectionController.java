package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.FileAlreadyExistsException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.board.registration.BoardConnectionFieldException;
import org.tubalabs.canai.app.board.registration.BoardConnectionFieldException.Field;
import org.tubalabs.canai.app.board.registration.BoardConnectionInput;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.git.GitCloneUrl;
import org.tubalabs.canai.integration.github.GitHubApp;
import org.tubalabs.canai.integration.github.GitHubAppException;
import org.tubalabs.canai.integration.github.GitHubRepositoryAccessException;

@Controller
@RequiredArgsConstructor
@Slf4j
class BoardConnectionController {
  private final BoardBaseService boards;
  private final StartupChecks startup;
  private final GitHubApp githubApp;

  @GetMapping("/boards/new")
  ModelAndView form(HttpSession session) {
    if (!startup.ready()) {
      return new ModelAndView("redirect:/setup");
    }
    return form(session, new BoardForm("", ""), HttpStatus.OK, null);
  }

  @PostMapping("/boards")
  ModelAndView connect(
      @RequestParam(name = "name", defaultValue = "") String name,
      @RequestParam(name = "gitPath", defaultValue = "") String gitPath,
      @RequestParam(name = "connectionToken", defaultValue = "") String token,
      HttpSession session) {
    FormToken.require(session, token, "Reopen the Add board form.");
    if (!startup.ready()) {
      return new ModelAndView("redirect:/setup");
    }
    final BoardForm values = new BoardForm(name, gitPath);
    try {
      final BoardBaseDbo board = boards.connect(name, gitPath);
      return new ModelAndView("redirect:/r/" + board.id() + "/");
    } catch (final FileAlreadyExistsException | DirectoryNotEmptyException e) {
      return form(session, values, HttpStatus.CONFLICT,
          "That name matches an existing board folder. Choose a different board name.");
    } catch (final BoardConnectionFieldException e) {
      final String fieldError = e.getField() == Field.NAME ? "nameError" : "gitPathError";
      return form(session, values, HttpStatus.BAD_REQUEST, null)
          .addObject(fieldError, e.getMessage());
    } catch (final IllegalArgumentException e) {
      return form(session, values, HttpStatus.BAD_REQUEST, e.getMessage());
    } catch (final GitHubRepositoryAccessException e) {
      return form(session, values, HttpStatus.FORBIDDEN, null)
          .addObject("githubAccessError", e.getMessage());
    } catch (final GitCheckoutException | GitHubAppException e) {
      return form(session, values, HttpStatus.BAD_GATEWAY, e.getMessage());
    } catch (final IOException e) {
      log.error("Could not save the board connection", e);
      return form(session, values, HttpStatus.INTERNAL_SERVER_ERROR,
          "Could not save this board in the runtime folder.");
    }
  }

  private ModelAndView form(
      HttpSession session, BoardForm values, HttpStatus status, String error) {
    final ModelAndView page = new ModelAndView("board/add", status);
    page.addObject("form", values);
    page.addObject("error", error);
    page.addObject("boardNamePattern", BoardConnectionInput.NAME_PATTERN);
    page.addObject("boardNameMaxLength", BoardConnectionInput.MAX_NAME_LENGTH);
    page.addObject("gitUrlPattern", GitCloneUrl.PATTERN);
    page.addObject("gitUrlMaxLength", GitCloneUrl.MAX_LENGTH);
    page.addObject("githubAppConfigured", githubApp.configured());
    page.addObject("connectionToken", FormToken.forSession(session));
    return page;
  }

  private record BoardForm(String name, String gitPath) {
  }
}
