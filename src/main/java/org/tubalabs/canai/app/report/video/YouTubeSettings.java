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

  public Optional<ClientView> client(BoardBaseDbo board) throws IOException {
    return store(board).savedClient().map(client -> new ClientView(client.clientId(),
        client.redirectUri(), client.revision()));
  }

  public void configure(BoardBaseDbo board, Optional<UUID> revision, String id, String secret,
      String redirect) throws IOException {
    final VideoStore store = store(board);
    final Optional<YouTubeClientDbo> saved = store.savedClient();
    if (!saved.map(YouTubeClientDbo::revision).equals(revision)) {
      throw new IllegalArgumentException("Google client changed. Reopen YouTube settings.");
    }
    final YouTubeClientDbo next = YouTubeClientSettings.prepare(saved, id.strip(), secret,
        YouTubeClientSettings.callback(board.id(), redirect.strip()));
    final Optional<YouTubeSettingsDbo> channel = store.settings();
    if (channel.isPresent()) {
      if (saved.isPresent() && !saved.get().clientId().equals(next.clientId())) {
        throw new IllegalArgumentException("Disconnect the channel before changing client ID.");
      }
      if (saved.isEmpty() || !saved.get().clientSecret().equals(next.clientSecret())) {
        YouTubeClientSettings.verify(api, next.client(), channel.get());
      }
    }
    synchronized (this) {
      if (!saved.equals(store.savedClient()) || !channel.map(YouTubeSettingsDbo::authorization)
          .equals(store.settings().map(YouTubeSettingsDbo::authorization))) {
        throw new IllegalArgumentException("Connection changed. Reopen YouTube settings.");
      }
      store.save(next);
    }
  }

  public Authorization authorize(BoardBaseDbo board, String state, String verifier)
      throws IOException {
    final VideoStore store = store(board);
    final YouTubeClientDbo client = store.savedClient().orElseThrow();
    if (store.settings().isPresent()) {
      throw new IOException("Disconnect the current channel first.");
    }
    return new Authorization(api.authorize(client.client(), state, verifier), client.revision());
  }

  public void connect(BoardBaseDbo board, String code, String verifier, UUID clientRevision)
      throws IOException {
    final VideoStore store = store(board);
    final YouTubeClientDbo client = store.savedClient()
        .filter(value -> value.revision().equals(clientRevision))
        .orElseThrow(() -> new IOException("Google client changed."));
    final Grant grant = api.exchange(client.client(), code, verifier);
    final Channel channel = api.channel(grant.access());
    synchronized (this) {
      if (store.settings().isPresent() || !store.savedClient().equals(Optional.of(client))) {
        throw new IOException("YouTube connection changed.");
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

  public record ClientView(String clientId, URI redirectUri, UUID revision) {
  }

  public record Authorization(URI url, UUID clientRevision) {
  }

  public record View(Optional<Channel> channel, Optional<UUID> authorization,
                     UploadOptions options, boolean enabled, boolean blog, List<String> pending) {
  }
}
