package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.net.URI;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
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
import org.springframework.web.util.WebUtils;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.report.video.UploadOptions;
import org.tubalabs.canai.app.report.video.YouTubeSettings;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;

@Controller
@RequestMapping("/r/{id}/settings/youtube")
@RequiredArgsConstructor
class YouTubeController {
  private static final String PAGE = "redirect:/r/{id}/settings/youtube";
  private static final String FLOW = YouTubeController.class.getName();
  private final BoardBaseService boards;
  private final YouTubeSettings settings;
  private final RestartAdmission admission;

  @GetMapping
  ModelAndView page(@PathVariable String id, HttpSession session) throws IOException {
    final BoardBaseDbo board = board(id);
    final ModelAndView page = new ModelAndView("board/youtube")
        .addObject("board", board).addObject("settingsToken", FormToken.forSession(session));
    try {
      return page.addObject("youtube", settings.view(board));
    } catch (final IOException | RuntimeException e) {
      return page.addObject("error", "Check local blog and YouTube settings.");
    }
  }

  @PostMapping("/authorize")
  String authorize(@PathVariable String id, @RequestParam String settingsToken,
      @RequestParam(defaultValue = "false") boolean agree, HttpSession session,
      RedirectAttributes redirect) throws IOException {
    require(session, settingsToken);
    final BoardBaseDbo board = board(id);
    if (!agree) {
      return error(redirect, "Accept the terms and privacy policy before connecting.");
    }
    final String state = UUID.randomUUID().toString();
    final String verifier = UUID.randomUUID() + "-" + UUID.randomUUID();
    try {
      final URI url = settings.authorize(board, state, verifier);
      session.setAttribute(FLOW, new Flow(board.id(), board.gitPath(), state, verifier,
          Instant.now().plusSeconds(600), url));
      return PAGE + "/google";
    } catch (final IOException | RuntimeException e) {
      return error(redirect, "Check youtube-client.yml in the board registration.");
    }
  }

  @GetMapping("/google")
  void google(@PathVariable String id, HttpSession session, HttpServletResponse response)
      throws IOException {
    final Flow flow = flow(session, board(id));
    response.setHeader("Cache-Control", "no-store");
    response.sendRedirect(flow.url().toString());
  }

  @GetMapping("/callback")
  String callback(@PathVariable String id, @RequestParam(defaultValue = "") String state,
      @RequestParam(defaultValue = "") String code, HttpSession session,
      HttpServletResponse response, RedirectAttributes redirect) throws IOException {
    response.setHeader("Cache-Control", "no-store");
    response.setHeader("Referrer-Policy", "no-referrer");
    final BoardBaseDbo board = board(id);
    final Flow flow;
    synchronized (WebUtils.getSessionMutex(session)) {
      flow = flow(session, board);
      if (!flow.state().equals(state)) {
        throw new ResponseStatusException(HttpStatus.FORBIDDEN);
      }
      session.removeAttribute(FLOW);
    }
    if (code.isBlank()) {
      return error(redirect, "Authorization cancelled.");
    }
    final Permit write = admission.write()
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE));
    try (write) {
      settings.connect(board, code, flow.verifier());
      return PAGE;
    } catch (final IOException | RuntimeException e) {
      return error(redirect, "Authorization failed. Check channel access and reconnect.");
    }
  }

  @PostMapping("/enable")
  String enable(@PathVariable String id, @RequestParam String settingsToken,
      @RequestParam UUID authorization, @RequestParam String title,
      @RequestParam String description,
      @RequestParam String visibility, @RequestParam boolean kids,
      @RequestParam boolean synthetic,
      @RequestParam(defaultValue = "false") boolean consent, HttpSession session,
      RedirectAttributes redirect) throws IOException {
    require(session, settingsToken);
    if (!consent) {
      return error(redirect, "Confirm the automatic upload settings.");
    }
    final BoardBaseDbo board = board(id);
    try {
      settings.enable(board, authorization,
          new UploadOptions(title, description, visibility, kids, synthetic));
      return PAGE;
    } catch (final IllegalArgumentException e) {
      return error(redirect, e.getMessage());
    } catch (final IOException e) {
      return error(redirect, "Check the connected channel and saved blog settings.");
    }
  }

  @PostMapping("/disable")
  String disable(@PathVariable String id, @RequestParam String settingsToken,
      @RequestParam UUID authorization, @RequestParam(defaultValue = "false") boolean disconnect,
      HttpSession session, RedirectAttributes redirect) throws IOException {
    require(session, settingsToken);
    final BoardBaseDbo board = board(id);
    try {
      if (disconnect) {
        settings.disconnect(board, authorization);
      } else {
        settings.disable(board, authorization);
      }
      return PAGE;
    } catch (final IOException | RuntimeException e) {
      return error(redirect, "Check channel settings. Retry or revoke access in Google.");
    }
  }

  private static String error(RedirectAttributes redirect, String text) {
    redirect.addFlashAttribute("error", text);
    return PAGE;
  }

  private static void require(HttpSession session, String token) {
    FormToken.require(session, token, "Reopen YouTube settings.");
  }

  private static Flow flow(HttpSession session, BoardBaseDbo board) {
    if (session.getAttribute(FLOW) instanceof Flow flow && flow.id().equals(board.id())
        && flow.repository().equals(board.gitPath()) && flow.expires().isAfter(Instant.now())) {
      return flow;
    }
    throw new ResponseStatusException(HttpStatus.FORBIDDEN);
  }

  private BoardBaseDbo board(String id) throws IOException {
    return boards.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
  }

  private record Flow(String id, String repository, String state, String verifier, Instant expires,
                      URI url) {
  }
}
