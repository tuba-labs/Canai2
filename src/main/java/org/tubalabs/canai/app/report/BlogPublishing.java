package org.tubalabs.canai.app.report;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.restart.OwnershipAcquired;
import org.tubalabs.canai.app.settings.BlogSettingsDbo;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.HomepageLink;
import org.tubalabs.canai.board.InvalidSetting;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.github.GitHubRepository;

/** Serialize destination changes with push recovery, independently per board. */
@Service
@RequiredArgsConstructor
public class BlogPublishing {
  private final BoardBaseService boards;
  private final BoardSettingsManager settings;
  private final ReportDelivery delivery;
  private final Map<String, Object> locks = new ConcurrentHashMap<>();
  private final Map<BoardBaseDbo, String> status = new ConcurrentHashMap<>();

  @EventListener(OwnershipAcquired.class)
  void reset() {
    status.clear();
  }

  public String status(BoardBaseDbo board) {
    return status.getOrDefault(board, "Waiting for the next publishing check.");
  }

  public void save(BoardBaseDbo board, boolean publish, boolean details, boolean integrate,
      Optional<String> url, Optional<String> separate, HomepageLink link, String other)
      throws IOException {
    synchronized (lock(board)) {
      final BlogSettingsDbo saved = settings.blog(board);
      final Optional<String> destination = separate.map(value -> destination(board, value))
          .map(urlValue -> saved.separateRepository().filter(urlValue::equalsIgnoreCase)
              .orElse(urlValue));
      final boolean switching = !destination.equals(saved.separateRepository());
      final BlogSettingsDbo next = saved.toBuilder().publish(publish).details(details)
          .publicUrl(url.or(saved::publicUrl)).integrated(saved.integrated() || integrate)
          .separateRepository(destination).homepageLink(link)
          .otherUrl(link.validate(other)).build();
      if (switching && integrate && !saved.integrated()) {
        throw new InvalidSetting("blogDestination",
            "Change the repository and save before integrating.");
      }
      if (destination.isPresent() && (switching || publish)) {
        boards.blogRemote(GitHubRepository.fromCloneUrl(next.destination()).orElseThrow());
      }
      if (switching || integrate && !saved.integrated()) {
        settle(board, saved, switching);
      }
      settings.savePublishing(board, next);
      delivery.reset(board);
      status.remove(board);
    }
  }

  private static String destination(BoardBaseDbo board, String value) {
    final GitHubRepository target = GitHubRepository.fromCloneUrl(value.strip()).orElseThrow(
        () -> new InvalidSetting("repositoryUrl", "Enter an existing GitHub repository URL."));
    if (GitHubRepository.fromCloneUrl(board.gitPath())
        .filter(repo -> repo.cloneUrl().equalsIgnoreCase(target.cloneUrl())).isPresent()) {
      throw new InvalidSetting("blogDestination",
          "Choose Source repository for this GitHub project.");
    }
    return target.cloneUrl();
  }

  private ReportJournal journal(BoardBaseDbo board, BlogSettingsDbo blog) throws IOException {
    return new ReportJournal(boards.sourceCheckoutDirectory(board), board,
        blog.separateRepository());
  }

  private void settle(BoardBaseDbo board, BlogSettingsDbo saved, boolean switching)
      throws IOException {
    final ReportJournal journal = journal(board, saved);
    if (journal.attempt().isEmpty()) {
      return;
    }
    if (!switching) {
      throw new IllegalArgumentException("Finish the pending standalone publication before "
          + "switching. Enable standalone publishing and check delivery first.");
    }
    // Check a lost push acknowledgement once, before changing the saved destination.
    try {
      delivery.recover(board, journal, new ArrayList<>(journal.published()));
    } catch (final GitCheckoutException unavailable) {
      throw new IllegalArgumentException("Cannot confirm the last blog push. Restore read access "
          + "to the current repository and retry the switch.", unavailable);
    }
  }

  void scheduled(BoardBaseDbo board, Clock clock) throws IOException {
    synchronized (lock(board)) {
      final ReportJournal journal = journal(board, settings.blog(board));
      final Optional<Instant> retry = journal.retryAt();
      if (retry.filter(due -> due.isAfter(clock.instant())).isPresent()) {
        return;
      }
      try {
        deliver(board);
      } catch (final IOException | RuntimeException failure) {
        journal.retryAt(clock.instant().plusSeconds(60));
        throw failure;
      }
      if (retry.isPresent()) {
        journal.clearRetry();
      }
    }
  }

  void deliver(BoardBaseDbo board) throws IOException {
    synchronized (lock(board)) {
      try {
        final ReportDelivery.Result result = delivery.deliver(board);
        if (result == ReportDelivery.Result.UNCHANGED) {
          return;
        }
        if (result == ReportDelivery.Result.BUILD_ACCEPTED) {
          status.put(board, "Development log published to canai-blog. GitHub accepted the "
              + "build request. Check Actions or your custom build for deployment status.");
        } else if (settings.blog(board).integrated()) {
          status.put(board, "Development log checked. No new website build requested.");
        } else {
          status.put(board, "Standalone publishing check complete. Check Pages for deployment.");
        }
      } catch (final WebsiteBuildException failure) {
        status.put(board, failure.getMessage());
        throw failure;
      } catch (final IOException | RuntimeException failure) {
        status.put(board, "Blog delivery failed. Check Contents write access, branch protection, "
            + "and any conflicting branch or local history. Retrying in one minute.");
        throw failure;
      }
    }
  }

  private Object lock(BoardBaseDbo board) {
    return locks.computeIfAbsent(board.id(), ignored -> new Object());
  }
}
