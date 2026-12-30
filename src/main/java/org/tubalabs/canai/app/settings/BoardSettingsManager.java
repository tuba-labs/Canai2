package org.tubalabs.canai.app.settings;

import java.io.IOException;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.report.ReportReady;
import org.tubalabs.canai.app.restart.OwnershipAcquired;
import org.tubalabs.canai.app.settings.appearance.BoardAppearanceDbo;
import org.tubalabs.canai.board.BoardBranches;
import org.tubalabs.canai.board.BoardCacheDbo;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.CacheLifetimesDbo;
import org.tubalabs.canai.board.InvalidSetting;
import org.tubalabs.canai.integration.github.GitHubRepository;

@Service
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public class BoardSettingsManager {
  public static final int MIN_PARALLELISM = BoardSettingsResolver.MIN_PARALLELISM;
  public static final int MAX_PARALLELISM = BoardSettingsResolver.MAX_PARALLELISM;
  public static final int MAX_RESOURCE_LEASES = BoardSettingsResolver.MAX_RESOURCE_LEASES;
  public static final int DEFAULT_WRITE_PARALLELISM =
      BoardSettingsResolver.DEFAULT_WRITE_PARALLELISM;
  public static final int DEFAULT_READ_ONLY_PARALLELISM =
      BoardSettingsResolver.DEFAULT_READ_ONLY_PARALLELISM;
  public static final int DEFAULT_MAX_RESOURCE_LEASES =
      BoardSettingsResolver.DEFAULT_MAX_RESOURCE_LEASES;
  public static final int DEFAULT_RECOVERY_TIMEOUT_SECONDS =
      BoardSettingsResolver.DEFAULT_RECOVERY_TIMEOUT_SECONDS;
  public static final int DEFAULT_HOOK_TIMEOUT_SECONDS =
      BoardSettingsResolver.DEFAULT_HOOK_TIMEOUT_SECONDS;

  private static final BoardSettingsDbo EMPTY = BoardSettingsDbo.builder().build();

  private final BoardSettingsStore store;
  private final BlogSettingsStore blogs;
  private final BoardSettingsResolver resolver;
  private final ApplicationEventPublisher events;
  private final ConcurrentMap<String, Object> branchLocks = new ConcurrentHashMap<>();

  private final ConcurrentMap<String, Boolean> manualChecks = new ConcurrentHashMap<>();
  private volatile CacheLifetimesDbo intervals;

  @EventListener(OwnershipAcquired.class)
  synchronized void resetIntervals() {
    intervals = null;
    manualChecks.clear();
  }

  public CacheLifetimesDbo cacheLifetimes() {
    final CacheLifetimesDbo current = intervals;
    if (current != null) {
      return current;
    }
    try {
      return loadCacheLifetimes();
    } catch (final IOException unavailable) {
      return CacheLifetimesDbo.DEFAULTS;
    }
  }

  public synchronized CacheLifetimesDbo loadCacheLifetimes() throws IOException {
    if (intervals == null) {
      intervals = store.loadIntervals();
    }
    return intervals;
  }

  public synchronized void saveCacheLifetimes(CacheLifetimesDbo values) throws IOException {
    store.saveIntervals(values);
    intervals = values;
  }

  public boolean manualProblems(BoardBaseDbo board) {
    final Boolean current = manualChecks.get(board.id());
    if (current != null) {
      return current;
    }
    try {
      return manualProblems(boardOverrides(board));
    } catch (final IOException unavailable) {
      // Keep maintenance available until the next successful board settings read.
      manualChecks.putIfAbsent(board.id(), false);
      return false;
    }
  }

  private static boolean manualProblems(BoardSettingsDbo settings) {
    return settings.cacheSeconds().map(BoardCacheDbo::manualProblems).orElse(false);
  }

  public void knowledgeEnabled(BoardBaseDbo board, boolean enabled) throws IOException {
    synchronized (branchLock(board)) {
      store.saveBoard(board, boardOverrides(board).toBuilder().knowledgeDisabled(!enabled).build());
    }
  }

  public boolean knowledgeDisabled(BoardBaseDbo board) throws IOException {
    return boardOverrides(board).knowledgeDisabled();
  }

  public void saveManualProblems(BoardBaseDbo board, boolean manual) throws IOException {
    synchronized (branchLock(board)) {
      final BoardSettingsDbo updated = boardOverrides(board).toBuilder()
          .cacheSeconds(manual ? Optional.of(new BoardCacheDbo(true)) : Optional.empty()).build();
      store.saveBoard(board, updated);
      manualChecks.put(board.id(), manual);
    }
  }

  public Optional<BoardSettingsDbo> loadAppSettings() throws IOException {
    return store.loadApp();
  }

  public BoardSettingsDbo loadAppDefaults() throws IOException {
    return resolver.appDefaults(loadAppSettings().orElse(EMPTY));
  }

  public synchronized void saveAppSettings(BoardSettingsDbo settings) throws IOException {
    final BoardSettingsDbo defaults = BoardSettingsResolver.withSchedulingDefaults(settings);
    resolver.validate(defaults, true);
    store.saveApp(defaults);
    events.publishEvent(DeploymentInterval.from(defaults));
    events.publishEvent(new ResourceLimitChanged(defaults.maxResourceLeases().orElseThrow()));
  }

  /** Returns the saved settings for this board, including only its own overrides. */
  public Optional<BoardSettingsDbo> loadActualSettings(BoardBaseDbo board) throws IOException {
    final Boolean before = manualChecks.get(board.id());
    final Optional<BoardSettingsDbo> saved = store.loadBoard(board)
        .map(BoardSettingsResolver::boardFields);
    final boolean loaded = manualProblems(saved.orElse(EMPTY));
    // Pick up checkout changes without letting a slow read undo a concurrent save.
    manualChecks.compute(board.id(), (id, current) -> current == before ? loaded : current);
    return saved;
  }

  /** Save general settings without changing the registration's publishing consent. */
  public void saveBoardSettings(BoardBaseDbo board, BoardSettingsDbo settings) throws IOException {
    saveBoardSettings(board, settings, Section.ALL);
  }

  public enum Section {
    ALL, GENERAL, DEFAULTS, LAYOUT
  }

  public BoardConfiguration configuration(BoardBaseDbo board) throws IOException {
    return store.configuration(board);
  }

  public void confirmConfiguration(BoardBaseDbo board, String revision, boolean accept)
      throws IOException {
    synchronized (branchLock(board)) {
      final BoardSettingsDbo previous = boardOverrides(board);
      configuration(board).confirm(revision, accept);
      if (accept) {
        manualChecks.remove(board.id());
        final BoardSettingsDbo current = boardOverrides(board);
        events.publishEvent(new BoardLayoutChanged(board));
        events.publishEvent(new HookCoverageChanged(board));
        if (current.idleWorkspaceLimit() < previous.idleWorkspaceLimit()) {
          events.publishEvent(new WorkspacePoolReduced(board));
        }
      }
    }
  }

  public void saveBoardSettings(BoardBaseDbo board, BoardSettingsDbo settings, Section section)
      throws IOException {
    saveBoardSettings(board, settings, section, Optional.empty());
  }

  public void saveBoardSettings(BoardBaseDbo board, BoardSettingsDbo settings, Section section,
      Optional<BoardAppearanceDbo> appearance) throws IOException {
    synchronized (branchLock(board)) {
      final BoardSettingsDbo previous = boardOverrides(board);
      final BoardSettingsDbo scoped = switch (section) {
        case GENERAL -> generalFields(previous, settings);
        case DEFAULTS -> layoutFields(generalFields(settings, previous), previous);
        case LAYOUT -> layoutFields(previous, settings);
        case ALL -> settings;
      };
      final BoardSettingsDbo updated = validateOverrides(board, scoped.toBuilder()
          .knowledgeDisabled(previous.knowledgeDisabled())
          .cacheSeconds(previous.cacheSeconds()).build());
      configuration(board).save(updated, appearance);
      if (updated.aiOnlyTesting() != previous.aiOnlyTesting()
          || updated.quickRegister() != previous.quickRegister()
          || !updated.showWhip().equals(previous.showWhip())
          || !updated.runningPlacement().equals(previous.runningPlacement())) {
        events.publishEvent(new BoardLayoutChanged(board));
      }
      if (updated.idleWorkspaceLimit() < previous.idleWorkspaceLimit()) {
        events.publishEvent(new WorkspacePoolReduced(board));
      }
      if (!updated.testingBranch().equals(previous.testingBranch())) {
        events.publishEvent(new HookCoverageChanged(board));
      }
      manualChecks.put(board.id(), manualProblems(updated));
    }
  }

  private static BoardSettingsDbo generalFields(BoardSettingsDbo base, BoardSettingsDbo source) {
    return base.toBuilder().testingBranch(source.testingBranch())
        .workspacePoolSize(source.workspacePoolSize())
        .reservedWorkers(source.reservedWorkers())
        .singleImplementation(source.singleImplementation())
        .aiOnlyTesting(source.aiOnlyTesting())
        .editTicketDrafts(source.editTicketDrafts())
        .quickRegister(source.quickRegister())
        .maxFactCharacters(source.maxFactCharacters())
        .build();
  }

  private static BoardSettingsDbo layoutFields(BoardSettingsDbo base, BoardSettingsDbo source) {
    return base.toBuilder().runningPlacement(source.runningPlacement())
        .showWhip(source.showWhip()).build();
  }

  public HealthSettingsDbo health(BoardBaseDbo board) throws IOException {
    return store.health(board);
  }

  public void saveHealth(BoardBaseDbo board, HealthSettingsDbo value) throws IOException {
    synchronized (branchLock(board)) {
      store.saveHealth(board, value);
    }
  }

  public DreamSettingsDbo dreaming(BoardBaseDbo board) throws IOException {
    return store.dreaming(board);
  }

  public void saveDreaming(BoardBaseDbo board, boolean enabled, String start, String end,
      boolean autoApprove) throws IOException {
    saveDreaming(board, enabled, start, end, new DreamApprovalDbo(false, autoApprove, false));
  }

  public void saveDreaming(BoardBaseDbo board, boolean enabled, String start, String end,
      DreamApprovalDbo approval) throws IOException {
    saveDreaming(board, enabled, start, end, approval, dreaming(board).jobs());
  }

  public void saveDreaming(BoardBaseDbo board, boolean enabled, String start, String end,
      DreamApprovalDbo approval, DreamJobsDbo jobs) throws IOException {
    synchronized (branchLock(board)) {
      store.saveDreaming(board,
          new DreamSettingsDbo(board.gitPath(), enabled, start, end, false, approval, jobs));
    }
  }

  public ContextSettingsDbo context(BoardBaseDbo board) throws IOException {
    return store.context(board);
  }

  public void saveContext(BoardBaseDbo board, ContextSettingsDbo.Detail detail, int tokens)
      throws IOException {
    synchronized (branchLock(board)) {
      store.context(board, context(board).toBuilder().detail(detail).tokens(tokens).build());
    }
  }

  public void warningBytes(BoardBaseDbo board, int bytes) throws IOException {
    synchronized (branchLock(board)) {
      store.context(board, context(board).toBuilder().warningBytes(bytes).build());
    }
  }

  public void disableWarmup(BoardBaseDbo board) throws IOException {
    synchronized (branchLock(board)) {
      store.context(board, context(board).toBuilder().detail(ContextSettingsDbo.Detail.OFF).build());
    }
  }

  public boolean codebaseEnabled(BoardBaseDbo board) throws IOException {
    return store.codebase(board).enabled();
  }

  public void codebaseEnabled(BoardBaseDbo board, boolean enabled) throws IOException {
    synchronized (branchLock(board)) {
      store.codebase(board, enabled);
    }
  }

  public YoloSettingsDbo yolo(BoardBaseDbo board) throws IOException {
    return store.yolo(board);
  }

  public synchronized void saveYolo(BoardBaseDbo board, boolean enabled, boolean planning) throws IOException {
    synchronized (branchLock(board)) {
      final YoloSettingsDbo current = yolo(board);
      store.saveYolo(board, current.toBuilder().enabled(enabled)
          .planningRequired(!enabled ? current.planningRequired() : planning).build());
    }
  }

  public BlogSettingsDbo blog(BoardBaseDbo board) throws IOException {
    return blogs.read(board).orElseGet(() ->
        new BlogSettingsDbo(board.gitPath(), false, false, true, Optional.empty()));
  }

  public void savePublishing(BoardBaseDbo board, boolean publish, boolean details)
      throws IOException {
    savePublishing(board, publish, details, false, Optional.empty());
  }

  public void savePublishing(BoardBaseDbo board, boolean publish, boolean details,
      boolean integrate, Optional<String> publicUrl) throws IOException {
    synchronized (branchLock(board)) {
      final BlogSettingsDbo saved = blog(board);
      savePublishing(board, saved.toBuilder().publish(publish).details(details)
          .integrated(saved.integrated() || integrate).publicUrl(publicUrl.or(saved::publicUrl))
          .build());
    }
  }

  public void savePublishing(BoardBaseDbo board, BlogSettingsDbo proposed) throws IOException {
    synchronized (branchLock(board)) {
      final BoardSettingsDbo branches = boardOverrides(board);
      if (proposed.publish() && proposed.separateRepository().isEmpty()) {
        if (board.gitPath() == null || GitHubRepository.fromCloneUrl(board.gitPath()).isEmpty()) {
          throw new InvalidSetting("blogDestination",
              "Publishing requires a registered GitHub repository.");
        }
        validateBranches(branches, proposed);
      }
      if (proposed.homepageLink() == HomepageLink.TESTING && branches.testingBranch().isEmpty()) {
        throw new InvalidSetting("homepageLink", "Set a testing branch in Board settings first.");
      }
      final Optional<String> url = proposed.publicUrl().map(String::strip)
          .filter(value -> !value.isEmpty()).map(PublicBlogUrl::normalize);
      if (!proposed.integrated() && url.isPresent()) {
        throw new InvalidSetting("integrate", "Switch to integrated publishing for a custom URL.");
      }
      blogs.save(board, proposed.toBuilder().publicUrl(url).build());
      if (proposed.publish()) {
        events.publishEvent(new ReportReady(board));
      }
    }
  }

  BoardSettingsDbo validateOverrides(BoardBaseDbo board, BoardSettingsDbo scoped) {
    final Optional<BlogSettingsDbo> active = blogs.available(board).filter(BlogSettingsDbo::publish);
    final BoardSettingsDbo overrides = BoardSettingsResolver.boardFields(scoped).toBuilder()
        .publishBlog(active.isPresent()).build();
    active.ifPresent(blog -> validateBranches(overrides, blog));
    resolver.validate(overrides, false);
    return overrides;
  }

  static void validateBranches(BoardSettingsDbo branches, BlogSettingsDbo blog) {
    if (blog.separateRepository().isEmpty()) {
      BoardSettingsResolver.validateBlogBranches(branches, "gh-pages");
      if (blog.integrated()) {
        BoardSettingsResolver.validateBlogBranches(branches, "canai-blog");
      }
    }
  }

  public Object branchLock(BoardBaseDbo board) {
    return branchLocks.computeIfAbsent(board.id(), ignored -> new Object());
  }

  public BoardSettingsDbo loadScheduling() throws IOException {
    return BoardSettingsResolver.scheduling(loadAppSettings().orElse(EMPTY));
  }

  public BoardSettingsDbo boardScheduling(BoardBaseDbo board) throws IOException {
    return configuration(board).settings().orElse(EMPTY);
  }

  public Duration recoveryTimeout(BoardSettingsDbo appSettings) {
    return BoardSettingsResolver.recoveryTimeout(appSettings);
  }

  public Duration hookTimeout() throws IOException {
    return BoardSettingsResolver.hookTimeout(loadScheduling());
  }

  public BoardBranches loadBranches(BoardBaseDbo board) throws IOException {
    return loadActualSettings(board).map(BoardSettingsDbo::branches).orElseGet(BoardBranches::unset);
  }

  public BoardSettingsDbo boardOverrides(BoardBaseDbo board) throws IOException {
    return loadActualSettings(board).orElse(EMPTY);
  }

  /** Applies board overrides and resolves the harness used for each stage. */
  public BoardSettingsDbo loadEffectiveSettings(BoardBaseDbo board) throws IOException {
    final BoardSettingsDbo effective = loadTicketDefaults(board);
    try {
      if (effective.publishBlog()) {
        validateBranches(effective, blog(board));
      }
      resolver.validate(effective, true);
    } catch (final IllegalArgumentException e) {
      throw new IllegalStateException(e.getMessage(), e);
    }
    return effective;
  }

  /** Resolves board and app preferences even when some stages still need configuration. */
  public BoardSettingsDbo loadTicketDefaults(BoardBaseDbo board) throws IOException {
    final BoardSettingsDbo defaults = loadAppDefaults();
    return BoardSettingsResolver.overlay(defaults, boardOverrides(board));
  }
}
