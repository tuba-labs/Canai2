package org.tubalabs.canai.http;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.context.annotation.SessionScope;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;

/** Resolve board visibility on the request thread before starting any stream writers. */
@Component
@SessionScope
@RequiredArgsConstructor
public class DisplaySession {
  private final BoardBaseService boards;
  private final String partition = UUID.randomUUID().toString();
  private final Map<String, NavigationCounts.Cached> polls = new ConcurrentHashMap<>();

  /** Public worker name, independent of the servlet session ID and all form credentials. */
  public String partition() {
    return partition;
  }

  public BoardBaseDbo board(String id) throws IOException {
    return boards.find(id).orElseThrow();
  }

  List<BoardBaseDbo> navigation() throws IOException {
    return boards.list();
  }

  Map<String, NavigationCounts.Cached> polls() {
    return polls;
  }
}
