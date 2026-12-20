package org.tubalabs.canai.app.report.video;

import java.io.IOException;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.integration.youtube.YouTubeApi;
import org.tubalabs.canai.integration.youtube.YouTubeApi.Channel;
import org.tubalabs.canai.integration.youtube.YouTubeApi.Grant;

@Service
@RequiredArgsConstructor
public class YouTubeSettings {
  private final BoardBaseService boards;
  private final BoardSettingsManager settings;
  private final YouTubeApi api;

  VideoStore store(BoardBaseDbo board) throws IOException {
    return new VideoStore(boards.sourceCheckoutDirectory(board), board);
  }

  public View view(BoardBaseDbo board) throws IOException {
    final VideoStore store = store(board);
    final Optional<YouTubeSettingsDbo> saved = store.settings();
    final List<String> pending = new ArrayList<>();
    for (final UUID exchange : store.ids("jobs")) {
      try {
        store.job(exchange).ifPresent(job -> pending.add(job.ticket() + " · " + job.iteration()
            + " · " + job.problem().orElse(job.upload().isEmpty()
                ? "Waiting for manual testing" : "Queued")));
      } catch (final IOException | RuntimeException e) {
        pending.add("Unreadable local delivery " + exchange);
      }
    }
    return new View(saved.map(YouTubeSettingsDbo::channel),
        saved.map(YouTubeSettingsDbo::authorization),
        saved.map(YouTubeSettingsDbo::options).orElseGet(UploadOptions::defaults),
        saved.filter(YouTubeSettingsDbo::enabled).isPresent(),
        settings.boardOverrides(board).publishBlog(), List.copyOf(pending));
  }

  public URI authorize(BoardBaseDbo board, String state, String verifier) throws IOException {
    return api.authorize(store(board).client(), state, verifier);
  }

  public void connect(BoardBaseDbo board, String code, String verifier) throws IOException {
    final VideoStore store = store(board);
    final Grant grant = api.exchange(store.client(), code, verifier);
    final Channel channel = api.channel(grant.access());
    synchronized (this) {
      if (store.settings().isPresent()) {
        throw new IOException("Disconnect the current channel first.");
      }
      store.save(new YouTubeSettingsDbo(board.gitPath(), UUID.randomUUID(), channel,
          grant.refresh(), false, UploadOptions.defaults(), Instant.now()));
    }
  }

  public synchronized void enable(BoardBaseDbo board, UUID authorization, UploadOptions options)
      throws IOException {
    if (!settings.boardOverrides(board).publishBlog()) {
      throw new IllegalArgumentException("Enable GitHub Pages first.");
    }
    final VideoStore store = store(board);
    final YouTubeSettingsDbo saved = current(store, authorization);
    store.save(saved.toBuilder().enabled(true).options(options).build());
    for (final UUID exchange : store.ids("jobs")) {
      final Optional<VideoJobDbo> invalid = store.job(exchange)
          .filter(job -> job.upload().isEmpty() && job.problem().isPresent());
      if (invalid.isPresent()) {
        final VideoJobDbo job = invalid.get();
        new VideoCapture(board, boards.sourceCheckoutDirectory(board))
            .testing(job.ticket(), job.iteration(), exchange, settings.blog(board));
      }
    }
  }

  public synchronized void disable(BoardBaseDbo board, UUID authorization) throws IOException {
    final VideoStore store = store(board);
    store.save(current(store, authorization).toBuilder().enabled(false).build());
  }

  public void disconnect(BoardBaseDbo board, UUID authorization) throws IOException {
    disable(board, authorization);
    final VideoStore store = store(board);
    api.revoke(current(store, authorization).refreshToken());
    forget(store, authorization);
  }

  synchronized void forget(VideoStore store, UUID authorization) throws IOException {
    current(store, authorization);
    store.disconnect();
  }

  synchronized void verified(VideoStore store, UUID authorization, Channel channel)
      throws IOException {
    store.save(current(store, authorization).toBuilder()
        .channel(channel).verified(Instant.now()).build());
  }

  YouTubeSettingsDbo current(VideoStore store, UUID authorization) throws IOException {
    return store.settings().filter(value -> value.authorization().equals(authorization))
        .orElseThrow(() -> new IOException("YouTube authorization changed."));
  }

  boolean enabled(BoardBaseDbo board, VideoStore store, UUID authorization) throws IOException {
    return current(store, authorization).enabled() && settings.boardOverrides(board).publishBlog();
  }

  public record View(Optional<Channel> channel, Optional<UUID> authorization,
                     UploadOptions options, boolean enabled, boolean blog, List<String> pending) {
  }
}
