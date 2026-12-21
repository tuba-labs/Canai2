package org.tubalabs.canai.app.report.video;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.report.ReportReady;
import org.tubalabs.canai.app.report.video.webm.WebmRecording;
import org.tubalabs.canai.integration.youtube.YouTubeApi;
import org.tubalabs.canai.integration.youtube.YouTubeApi.Channel;
import org.tubalabs.canai.integration.youtube.YouTubeApi.ExpiredSession;
import org.tubalabs.canai.integration.youtube.YouTubeApi.Progress;
import org.tubalabs.canai.integration.youtube.YouTubeApi.Revoked;

@Service
@RequiredArgsConstructor
@Slf4j
public class VideoDelivery {
  private final YouTubeSettings settings;
  private final YouTubeApi api;
  private final ApplicationEventPublisher events;

  public void deliver(BoardBaseDbo board) throws IOException {
    final VideoStore store = settings.store(board);
    store.cleanOrphans();
    final Optional<YouTubeSettingsDbo> saved = store.settings();
    if (saved.isEmpty()) {
      return;
    }
    final YouTubeSettingsDbo account = saved.get();
    try {
      for (final UUID exchange : store.ids("jobs")) {
        try {
          final Optional<VideoJobDbo> job = store.job(exchange);
          if (job.isPresent()) {
            process(board, store, account, job.get());
          }
        } catch (final Revoked revoked) {
          throw revoked;
        } catch (final IOException | RuntimeException e) {
          log.warn("Check local YouTube delivery {} on {}", exchange, board.id());
        }
      }
      if (account.verified().plus(Duration.ofDays(1)).isBefore(Instant.now())) {
        refresh(board, store, account);
      }
    } catch (final Revoked revoked) {
      settings.forget(store, account.authorization());
      log.warn("YouTube authorization for {} expired. Reconnect in Development blog.", board.id());
    }
  }

  private void process(BoardBaseDbo board, VideoStore store, YouTubeSettingsDbo account,
      VideoJobDbo job) throws IOException {
    if (!account.authorization().equals(job.authorization())) {
      settings.current(store, account.authorization());
      store.discard(job.exchange());
      return;
    }
    if (store.linked(job.exchange())
        || job.created().plus(Duration.ofDays(7)).isBefore(Instant.now())) {
      store.discard(job.exchange());
      return;
    }
    if (job.held() || job.upload().isEmpty() || job.retry().isAfter(Instant.now())
        || !settings.enabled(board, store, job.authorization())) {
      return;
    }
    try {
      upload(board, store, account, job);
    } catch (final Revoked revoked) {
      throw revoked;
    } catch (final ExpiredSession expired) {
      problem(store, job, true, "Session expired. Check YouTube Studio before recovery.");
    } catch (final IOException | RuntimeException e) {
      problem(store, job, false, "YouTube unavailable. Retrying in one minute.");
    }
  }

  private void problem(VideoStore store, VideoJobDbo job, boolean held, String message)
      throws IOException {
    log.warn("YouTube delivery for {}. {}", job.ticket(), message);
    // A session may have been durably created immediately before the failure.
    final Optional<VideoJobDbo> latest = store.job(job.exchange());
    if (latest.isPresent()) {
      store.save(latest.get().toBuilder().held(held).problem(Optional.of(message))
          .retry(Instant.now().plusSeconds(60)).build());
    }
  }

  private void upload(BoardBaseDbo board, VideoStore store, YouTubeSettingsDbo account,
      VideoJobDbo job) throws IOException {
    final byte[] bytes = store.mediaContent(job.exchange());
    if (bytes.length > WebmRecording.LIMIT || !job.digest().equals(VideoCapture.digest(bytes))) {
      problem(store, job, true, "Recording changed. Upload stopped.");
      return;
    }
    final String token = access(store, account).token();
    final URI session;
    final int offset;
    if (job.session().isPresent()) {
      session = job.session().get();
      final Progress status = api.probe(token, session, bytes.length);
      if (status.video().isPresent() || status.retrySeconds() > 0) {
        record(board, store, job, status);
        return;
      }
      offset = status.offset();
    } else {
      if (!settings.enabled(board, store, job.authorization())) {
        return;
      }
      session = api.begin(token, job.upload().orElseThrow(), bytes.length);
      synchronized (settings) {
        settings.current(store, job.authorization());
        store.save(job.toBuilder().session(Optional.of(session)).build());
      }
      offset = 0;
    }
    if (settings.enabled(board, store, job.authorization())) {
      final Progress result = api.send(token, session, bytes, offset);
      record(board, store, job.toBuilder().session(Optional.of(session)).build(), result);
    }
  }

  private void record(BoardBaseDbo board, VideoStore store, VideoJobDbo job, Progress progress)
      throws IOException {
    synchronized (settings) {
      settings.current(store, job.authorization());
      if (progress.video().isPresent()) {
        store.save(new VideoLinkDbo(job.exchange(), job.ticket(), job.iteration(),
            progress.video().get(), Instant.now()));
        events.publishEvent(new ReportReady(board));
        store.discard(job.exchange());
      } else {
        store.save(job.toBuilder().problem(Optional.empty())
            .retry(Instant.now().plusSeconds(Math.max(5, progress.retrySeconds()))).build());
      }
    }
  }

  private record Access(String token, Channel channel) {
    @Override
    public String toString() {
      return "YouTube access";
    }
  }

  private Access access(VideoStore store, YouTubeSettingsDbo account) throws IOException {
    final String token = api.refresh(store.client(), account.refreshToken());
    final Channel channel = api.channel(token);
    if (!channel.id().equals(account.channel().id())) {
      throw new IOException("Unexpected YouTube channel.");
    }
    return new Access(token, channel);
  }

  private void refresh(BoardBaseDbo board, VideoStore store, YouTubeSettingsDbo account)
      throws IOException {
    final Access access = access(store, account);
    for (final UUID exchange : store.ids("links")) {
      final VideoLinkDbo link = store.link(exchange);
      if (link.verified().plus(Duration.ofDays(14)).isBefore(Instant.now())) {
        final boolean present = api.available(access.token(), account.channel().id(), link.video());
        synchronized (settings) {
          settings.current(store, account.authorization());
          if (present) {
            store.save(link.toBuilder().verified(Instant.now()).build());
          } else {
            store.unlink(exchange);
            events.publishEvent(new ReportReady(board));
          }
        }
      }
    }
    settings.verified(store, account.authorization(), access.channel());
  }
}
