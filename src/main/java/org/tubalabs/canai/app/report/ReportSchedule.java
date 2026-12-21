package org.tubalabs.canai.app.report;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.report.video.VideoDelivery;
import org.tubalabs.canai.app.restart.AdmissionOpened;
import org.tubalabs.canai.app.restart.CoalescingTask;
import org.tubalabs.canai.app.restart.OwnershipAcquired;
import org.tubalabs.canai.app.restart.RestartAdmission;

@Component
@ConditionalOnProperty(name = "canai.engine.enabled", matchIfMissing = true)
@Slf4j
final class ReportSchedule {
  private final BoardBaseService boards;
  private final BlogPublishing reports;
  private final VideoDelivery videos;
  private final RestartAdmission admission;
  private final Clock clock;
  private final Executor executor;
  private final CoalescingTask scan;
  private final Map<BoardBaseDbo, CoalescingTask> publishing = new ConcurrentHashMap<>();
  private final Map<BoardBaseDbo, CoalescingTask> uploads = new ConcurrentHashMap<>();
  private final Map<BoardBaseDbo, Instant> videoRetry = new ConcurrentHashMap<>();

  @Autowired
  ReportSchedule(BoardBaseService boards, BlogPublishing reports, VideoDelivery videos,
      RestartAdmission admission) {
    this(boards, reports, videos, admission, Clock.systemUTC(), Thread::startVirtualThread);
  }

  ReportSchedule(BoardBaseService boards, BlogPublishing reports, VideoDelivery videos,
      RestartAdmission admission, Clock clock, Executor executor) {
    this.boards = boards;
    this.reports = reports;
    this.videos = videos;
    this.admission = admission;
    this.clock = clock;
    this.executor = executor;
    scan = new CoalescingTask(admission::reconciliation, executor, this::scanBoards);
  }

  @EventListener(OwnershipAcquired.class)
  void reset() {
    publishing.clear();
    uploads.clear();
    videoRetry.clear();
  }

  @Scheduled(fixedDelay = 5000)
  @EventListener(AdmissionOpened.class)
  void publish() {
    scan.request();
  }

  private void scanBoards() {
    try {
      for (final BoardBaseDbo board : boards.list()) {
        schedule(board);
        uploads.computeIfAbsent(board, key -> new CoalescingTask(admission::background,
            executor, () -> upload(key))).request();
      }
    } catch (final IOException | RuntimeException failure) {
      log.warn("Could not check boards for publication", failure);
    }
  }

  @EventListener
  void ready(ReportReady event) {
    schedule(event.board());
  }

  private void schedule(BoardBaseDbo board) {
    publishing.computeIfAbsent(board, key -> new CoalescingTask(admission::reconciliation,
        executor, () -> publish(key))).request();
  }

  private void publish(BoardBaseDbo board) {
    try {
      final ReportJournal journal = new ReportJournal(boards.sourceCheckoutDirectory(board), board);
      final Optional<Instant> retry = journal.retryAt();
      if (retry.filter(due -> due.isAfter(clock.instant())).isPresent()) {
        return;
      }
      try {
        reports.deliver(board);
      } catch (final IOException | RuntimeException failure) {
        journal.retryAt(clock.instant().plusSeconds(60));
        throw failure;
      }
      if (retry.isPresent()) {
        journal.clearRetry();
      }
    } catch (final IOException | RuntimeException failure) {
      log.warn("Blog publication for {} will retry", board.id(), failure);
    }
  }

  private void upload(BoardBaseDbo board) {
    if (videoRetry.getOrDefault(board, Instant.MIN).isAfter(clock.instant())) {
      return;
    }
    try {
      videos.deliver(board);
      videoRetry.remove(board);
    } catch (final IOException | RuntimeException failure) {
      videoRetry.put(board, clock.instant().plusSeconds(60));
      log.warn("YouTube delivery for {} will retry. Check authorization.", board.id());
    }
  }
}
