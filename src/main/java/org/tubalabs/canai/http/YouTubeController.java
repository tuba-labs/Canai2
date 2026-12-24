package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.net.URI;
import java.time.Instant;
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
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import org.springframework.web.util.WebUtils;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.report.video.UploadOptions;
import org.tubalabs.canai.app.report.video.YouTubeSettings;
import org.tubalabs.canai.app.report.video.YouTubeSettings.Authorization;
import org.tubalabs.canai.app.report.video.YouTubeSettings.ClientView;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.board.InvalidSetting;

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
  ModelAndView page(@PathVariable String id, HttpSession session, HttpServletRequest request)
      throws IOException {
    final BoardBaseDbo board = board(id);
    final ModelAndView page = new ModelAndView("board/youtube")
        .addObject("board", board).addObject("settingsToken", FormToken.forSession(session));
    try {
      page.addObject("youtube", settings.view(board));
      final Optional<ClientView> client = settings.client(board);
      final URI callback = client.map(ClientView::redirectUri)
          .orElseGet(() -> ServletUriComponentsBuilder.fromContextPath(request)
              .path("/r/{id}/settings/youtube/callback").buildAndExpand(id).toUri());
      final String host = callback.getHost();
      final boolean local = "localhost".equalsIgnoreCase(host)
          || "127.0.0.1".equals(host) || "[::1]".equals(host);
      return page.addObject("client", client.orElse(null))
          .addObject("callback", callback.toString())
          .addObject("callbackOrigin", callback.getScheme() + "://" + callback.getRawAuthority())
          .addObject("localCallback", local);
    } catch (final IOException | RuntimeException e) {
      return page.addObject("error", "Check local blog and YouTube settings.");
    }
  }

  @PostMapping("/client")
  ModelAndView configure(@PathVariable String id,
      @RequestParam(defaultValue = "") String settingsToken,
      @RequestParam Optional<UUID> revision, @RequestParam(defaultValue = "") String clientId,
      @RequestParam(defaultValue = "") String clientSecret,
      @RequestParam(defaultValue = "") String redirectUri, HttpSession session,
      @RequestHeader(name = "X-Canai-Form", defaultValue = "") String guarded,
      RedirectAttributes redirect) throws IOException {
    require(session, settingsToken);
    final BoardBaseDbo board = board(id);
    try {
      settings.configure(board, revision, clientId, clientSecret, redirectUri);
      redirect.addFlashAttribute("notice", "Google OAuth client saved.");
      return new ModelAndView(PAGE);
    } catch (final IllegalArgumentException invalid) {
      return rejected(guarded, redirect, invalid);
    } catch (final IOException failure) {
      final String message = "Could not save the Google client. Check local storage.";
      return failure(guarded, redirect, message);
    }
  }

  @PostMapping("/authorize")
  ModelAndView authorize(@PathVariable String id, @RequestParam String settingsToken,
      @RequestParam(defaultValue = "false") boolean agree, HttpSession session,
      @RequestHeader(name = "X-Canai-Form", defaultValue = "") String guarded,
      RedirectAttributes redirect) throws IOException {
    require(session, settingsToken);
    final BoardBaseDbo board = board(id);
    if (!agree) {
      final String message = "Accept the terms and privacy policy before connecting.";
      return rejected(guarded, redirect, new InvalidSetting("agree", message));
    }
    final String state = UUID.randomUUID().toString();
    final String verifier = UUID.randomUUID() + "-" + UUID.randomUUID();
    try {
      final Authorization authorization = settings.authorize(board, state, verifier);
      session.setAttribute(FLOW, new Flow(board.id(), board.gitPath(), state, verifier,
          Instant.now().plusSeconds(600), authorization));
      return new ModelAndView(PAGE + "/google");
    } catch (final IOException | RuntimeException e) {
      final String message = "Save the Google OAuth client and disconnect any current channel.";
      return failure(guarded, redirect, message);
    }
  }

  @GetMapping("/google")
  void google(@PathVariable String id, HttpSession session, HttpServletResponse response)
      throws IOException {
    final Flow flow = flow(session, board(id));
    response.setHeader("Cache-Control", "no-store");
    response.sendRedirect(flow.authorization().url().toString());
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
      settings.connect(board, code, flow.verifier(), flow.authorization().clientRevision());
      return PAGE;
    } catch (final IOException | RuntimeException e) {
      return error(redirect, "Authorization failed. Check the Google client ID, secret, "
          + "registered callback and channel access, then reconnect.");
    }
  }

  @PostMapping("/enable")
  ModelAndView enable(@PathVariable String id, @RequestParam String settingsToken,
      @RequestParam UUID authorization, @RequestParam String title,
      @RequestParam String description,
      @RequestParam String visibility, @RequestParam boolean kids,
      @RequestParam boolean synthetic,
      @RequestParam(defaultValue = "false") boolean consent, HttpSession session,
      @RequestHeader(name = "X-Canai-Form", defaultValue = "") String guarded,
      RedirectAttributes redirect) throws IOException {
    require(session, settingsToken);
    if (!consent) {
      final String message = "Confirm the automatic upload settings.";
      return rejected(guarded, redirect, new InvalidSetting("consent", message));
    }
    final BoardBaseDbo board = board(id);
    try {
      settings.enable(board, authorization,
          new UploadOptions(title, description, visibility, kids, synthetic));
      return new ModelAndView(PAGE);
    } catch (final IllegalArgumentException e) {
      return rejected(guarded, redirect, e);
    } catch (final IOException e) {
      final String message = "Check the connected channel and saved blog settings.";
      return failure(guarded, redirect, message);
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

  private static ModelAndView rejected(String guarded, RedirectAttributes redirect,
      IllegalArgumentException invalid) {
    return "1".equals(guarded) ? IntegrationError.invalid(invalid)
        : new ModelAndView(error(redirect, invalid.getMessage()));
  }

  private static ModelAndView failure(String guarded, RedirectAttributes redirect, String message) {
    return "1".equals(guarded) ? IntegrationError.storage(message)
        : new ModelAndView(error(redirect, message));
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
                      Authorization authorization) {
  }
}
