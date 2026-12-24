package org.tubalabs.canai.app.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.notification.delivery.DeliveryFixture;
import org.tubalabs.canai.app.notification.settings.Destination;
import org.tubalabs.canai.app.notification.settings.Destination.Subscriptions;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.app.report.ReportPublished.Type;
import org.tubalabs.canai.app.report.ReportSnapshot.Status;
import org.tubalabs.canai.app.report.site.BlogRenderer;
import org.tubalabs.canai.app.report.video.UploadOptions;
import org.tubalabs.canai.app.report.video.VideoCapture;
import org.tubalabs.canai.app.report.video.VideoDelivery;
import org.tubalabs.canai.app.report.video.YouTubeSettings;
import org.tubalabs.canai.app.report.video.webm.VideoFixture;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.app.restart.RestartAdmission.Phase;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BlogSettingsDbo;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.HomepageLink;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.knowledge.DreamFinding.Action;
import org.tubalabs.canai.board.knowledge.DreamFinding.Kind;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.TestResolution;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.board.ticket.report.Excitement;
import org.tubalabs.canai.board.ticket.report.ImplementationReport;
import org.tubalabs.canai.board.ticket.report.ReportScreenshot;
import org.tubalabs.canai.board.ticket.subtask.SubtaskImage;
import org.tubalabs.canai.board.ticket.subtask.SubtaskImages.Verified;
import org.tubalabs.canai.board.ticket.subtask.SubtaskProgressDbo;
import org.tubalabs.canai.board.ticket.subtask.SubtaskWorkflow;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalTestDbo.TestResult;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.RunTiming;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptContracts;
import org.tubalabs.canai.integration.ai.prompts.contract.ReplyKind;
import org.tubalabs.canai.integration.git.GitRemote;
import org.tubalabs.canai.integration.git.MergeRefs;
import org.tubalabs.canai.integration.git.PagesBranch;
import org.tubalabs.canai.integration.git.PagesBranch.Target;
import org.tubalabs.canai.integration.github.GitHubAppException;
import org.tubalabs.canai.integration.github.GitHubRepository;
import org.tubalabs.canai.integration.github.WebsiteRepository;
import org.tubalabs.canai.integration.notification.BlogPost;
import org.tubalabs.canai.integration.notification.NotificationProvider.Access;
import org.tubalabs.canai.integration.notification.discord.DiscordFixture;
import org.tubalabs.canai.integration.youtube.YouTubeApi;
import org.tubalabs.canai.integration.youtube.YouTubeApi.Channel;
import org.tubalabs.canai.integration.youtube.YouTubeApi.Progress;
import org.tubalabs.canai.integration.youtube.YouTubeApi.Upload;
import org.tubalabs.canai.tools.IdGenerator;
import org.tubalabs.canai.tools.ManualClock;

@Tag("automated-integration")
class ReportDeliveryTest {
  private static final String CREDIT =
      "Created with <a href=\"https://www.tubalabs.org/Canai2/\">Canai</a>";
  private static final EngineChoice ENGINE = new EngineChoice("fixture", null, null);
  private static final String TESTED = "c".repeat(40);
  private static final String SOURCE = "b".repeat(40);
  private static final String TARGET = "a".repeat(40);
  private static final BoardBaseDbo BOARD = new BoardBaseDbo("team", "Team",
      "https://github.com/team/app.git", null);
  private static final URI URL = URI.create("https://team.github.io/app/post.html");
  private final BoardSettingsManager settings = mock(BoardSettingsManager.class);
  private final RestartAdmission admission = new RestartAdmission();
  private final List<ReportPublished> events = new ArrayList<>();
  private final List<ReportSnapshot> posts = new ArrayList<>();
  private final BlogRenderer renderer = new BlogRenderer();
  private ReportDelivery delivery;
  private final BoardTicketManager tickets = mock(BoardTicketManager.class);
  private final BoardPromptManager prompts = mock(BoardPromptManager.class);
  private TicketGitRepoStorage store;
  private TicketDbo ticket;
  private UUID goal;
  private boolean video;
  private boolean fail;
  private boolean confirmedRemotely;
  @TempDir
  Path root;

  @BeforeEach
  void setup() throws IOException {
    final PromptContracts contracts = new PromptContracts();
    when(prompts.validateSaved(any(TicketPromptRequestDbo.class), anyString())).thenAnswer(call ->
        contracts.forRequest(ReplyKind.IMPLEMENTATION, List.of(), List.of())
            .validate(call.getArgument(1)));
    store = new TicketGitRepoStorage(Files.createDirectory(root.resolve("board")),
        new IdGenerator(), Clock.systemUTC(), () -> BoardSettingsDbo.builder().build());
    when(tickets.forBoard(BOARD)).thenReturn(store);
    store.onTestingChange(new ReportCapture(BOARD, settings, store)::record, () -> {});
    configure(true, true);
    delivery = new ReportDelivery(tickets, settings, new ReportAssembler(prompts),
        new BlogDestination(), event -> events.add((ReportPublished) event), admission);
    ticket = store.register(filters(), List.of(), List.of("Open <menu>"), List.of(),
        "private tester");
    goal = store.goals().list(ticket.id(), false).getFirst().id();
  }

  private final class BlogDestination implements ReportPublisher {
    @Override
    public URI publish(BoardBaseDbo board, ReportSnapshot post) throws IOException {
      if (fail) {
        throw new IOException("Unavailable");
      }
      posts.add(post);
      return URL;
    }

    @Override
    public Optional<URI> recover(BoardBaseDbo board, PublicationDbo attempt) {
      return confirmedRemotely ? Optional.of(URL) : Optional.empty();
    }
  }

  private void configure(boolean enabled, boolean details) throws IOException {
    when(settings.blog(BOARD)).thenReturn(
        new BlogSettingsDbo(BOARD.gitPath(), enabled, details, false, Optional.empty()));
    when(settings.boardOverrides(BOARD)).thenReturn(BoardSettingsDbo.builder()
        .publishBlog(enabled).includeBlogDetails(details).build());
  }

  private static TicketDraft filters() {
    return new TicketDraft("Better <filters>", "private description", TicketPriority.MEDIUM,
        false, ENGINE, ENGINE);
  }

  private TicketDbo draft() {
    return store.tickets().createTicket(filters());
  }

  private TicketDbo submit(TicketDbo input, String change) throws IOException {
    final TicketId id = input.id();
    final TicketPromptRequestDbo request = store.prompts().create(id,
        input.responseVersion() == 0 ? PromptType.IMPLEMENTATION : PromptType.IMPLEMENTATION_RESUME,
        ENGINE, "private prompt", Optional.empty());
    if (video) {
      Files.write(root.resolve("demo.webm"), VideoFixture.clip());
      new VideoCapture(BOARD, store.checkout()).stage(root, root, id, request.id(),
          input.responseVersion() + 1, Optional.of(change));
    }
    final String reply = """
        {"source":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
         "target":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
         "testingCommit":"cccccccccccccccccccccccccccccccccccccccc",
         "outcome":"implemented","summary":"private summary","lessons":[],
        "proposedProductKnowledge":[],"report":{"excitement":"%s",
        "paragraphs":["%s","Choose <script> & save."],
        %s"images":[{"file":"filters.png","alt":"Filter menu"}]}}
        """.formatted(input.responseVersion() == 0 ? "EXCITING" : "UNEXCITING",
            change, video ? "\"video\":\"" + change + "\"," : "");
    final RunTiming timing = new RunTiming(5000, 1500, 500, OptionalLong.of(2000),
        OptionalLong.empty(), OptionalLong.of(250));
    store.promptResponses().record(new TicketPromptResponseDbo(id, request.id(), true, reply,
        request.timestamp(), Optional.of(ENGINE), Optional.empty(), Optional.empty(),
        Optional.of(timing)));
    final MergeRefs refs = new MergeRefs("branch", SOURCE, "test", TARGET, Optional.empty());
    final TicketMergeDbo checkpoint = new TicketMergeDbo(id, TicketMergeDbo.key(id), SOURCE,
        Optional.of(refs), Optional.of(TESTED)).toBuilder()
        .reportExchange(Optional.of(request.id())).build();
    ImageIO.write(new BufferedImage(30, 20, BufferedImage.TYPE_INT_RGB), "png",
        root.resolve("filters.png").toFile());
    final ReportScreenshot screenshot = ReportScreenshot.read(root,
        new ImplementationReport.Image("filters.png", "Filter menu"));
    return store.beginManualTest(store.beginIntegration(input.toBuilder()
        .status(TicketStatus.RUNNING).ticketSubState(Optional.of(TicketStatus.RUNNING.substate()
            .MERGING)).build(), checkpoint, List.of(screenshot)));
  }

  private void record(TestResult result) {
    store.testResponses().record(ticket.id(), goal, ticket.responseVersion(), "private tester",
        result, "private comment");
  }

  private BoardBaseService registry() throws IOException {
    final BoardBaseService boards = mock(BoardBaseService.class);
    when(boards.sourceCheckoutDirectory(BOARD)).thenReturn(root.resolve("src"));
    when(boards.boardCheckoutDirectory(BOARD)).thenReturn(store.checkout());
    when(boards.find(BOARD.id())).thenReturn(Optional.of(BOARD));
    when(boards.list()).thenReturn(List.of(BOARD));
    return boards;
  }

  @Test
  @Timeout(15)
  void captureWakesPublishingAndBothAnnouncementPartsWhileTicketStillRuns() throws Exception {
    final BoardBaseService boards = registry();
    final DiscordFixture discord = new DiscordFixture();
    final VideoDelivery videos = mock(VideoDelivery.class);
    final FutureTask<Void> preparing = new FutureTask<>(() -> {
      admission.awaitPrepared();
      return null;
    });
    final AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
    try (context; final Permit worker = admission.worker().orElseThrow()) {
      final DeliveryFixture fixture = new DeliveryFixture(context,
          new CanaiRuntimeDirectory("", root.toString()), boards, admission, Clock.systemUTC(),
          discord.provider());
      final ReportDelivery publisher = new ReportDelivery(tickets, settings,
          new ReportAssembler(prompts), new BlogDestination(), context, admission);
      final BlogPublishing blog = new BlogPublishing(boards, settings, publisher);
      final ReportSchedule schedule = new ReportSchedule(boards, blog, videos, admission,
          Clock.systemUTC(), fixture.jobs::add);
      context.registerBean(ReportSchedule.class, () -> schedule);
      context.refresh();
      store.onTestingChange(new ReportCapture(BOARD, settings, store)::record,
          () -> context.publishEvent(new ReportReady(BOARD)));
      final Subscriptions subscriptions = Subscriptions.builder().publication(true)
          .approval(true).build();
      fixture.settings.save("team", new Destination(
          UUID.randomUUID(), "News", "Discord", true, subscriptions), Optional.empty(),
          new Access("123456789012345678", "fixture"), false);
      admission.beginPreparation();
      assertThat(admission.status().phase()).isEqualTo(Phase.TICKETS);
      startAndAwaitBlock(preparing);
      schedule.publish();
      fixture.runJobs();
      verifyNoInteractions(videos);
      assertThat(admission.worker()).isEmpty();
      assertThat(admission.background()).isEmpty();
      for (int id = 101; id <= 104; id++) {
        discord.reply(200, "{\"id\":\"" + id + "\"}");
      }
      ticket = submit(ticket, "Public filter");
      assertThat(posts).isEmpty();
      fixture.runJobs();
      assertThat(posts).hasSize(1);
      assertThat(discord.requests()).hasSize(2);
      assertThat(discord.body(1).at("/message_reference/message_id").asText()).isEqualTo("101");
      record(TestResult.PASSED);
      fixture.runJobs();
      assertThat(posts).hasSize(2);
      assertThat(discord.requests()).hasSize(4);
      assertThat(discord.body(2).at("/message_reference/message_id").asText()).isEqualTo("101");
      assertThat(discord.body(3).at("/message_reference/message_id").asText()).isEqualTo("103");
      assertThat(preparing.isDone()).isFalse();
    }
    preparing.get(2, TimeUnit.SECONDS);
  }

  @Test
  @Timeout(20)
  void cutoffWaitsForPushAndWatermarkButLeavesLaterArticlesForNextOwner() throws Exception {
    final BoardBaseService boards = registry();
    final ReportJournal journal = new ReportJournal(store.checkout(), BOARD);
    final CountDownLatch pushing = new CountDownLatch(1);
    final CountDownLatch acknowledge = new CountDownLatch(1);
    final ReportPublisher git = mock(ReportPublisher.class);
    when(git.publish(eq(BOARD), any())).thenAnswer(call -> {
      pushing.countDown();
      assertThat(acknowledge.await(10, TimeUnit.SECONDS)).isTrue();
      return URL;
    });
    final ReportDelivery publisher = new ReportDelivery(tickets, settings,
        new ReportAssembler(prompts), git, event -> events.add((ReportPublished) event), admission);
    final ReportSchedule schedule = new ReportSchedule(boards,
        new BlogPublishing(boards, settings, publisher), mock(VideoDelivery.class), admission);
    submit(ticket, "First");
    submit(draft(), "Second");
    admission.prepare();
    schedule.ready(new ReportReady(BOARD));
    final FutureTask<List<PublicationDbo>> sealed = new FutureTask<>(() -> {
      admission.seal();
      return journal.published();
    });
    try {
      assertThat(pushing.await(10, TimeUnit.SECONDS)).isTrue();
      schedule.ready(new ReportReady(BOARD));
      admission.request();
      startAndAwaitBlock(sealed);
      assertThat(journal.attempt()).isPresent();
    } finally {
      acknowledge.countDown();
    }
    assertThat(sealed.get(5, TimeUnit.SECONDS)).hasSize(1);
    assertThat(journal.attempt()).isEmpty();
    verify(git).publish(eq(BOARD), any());
    final ReportDelivery next = new ReportDelivery(tickets, settings, new ReportAssembler(prompts),
        new BlogDestination(), event -> events.add((ReportPublished) event), new RestartAdmission());
    next.deliver(BOARD);
    assertThat(journal.published()).hasSize(2);
    assertThat(events).hasSize(2).extracting(ReportPublished::ticket).doesNotHaveDuplicates();
  }

  @Test
  void replacementChecksPersistedBlogRetryBeforeResuming() throws Exception {
    final BoardBaseService boards = registry();
    final BlogPublishing blog = new BlogPublishing(boards, settings, delivery);
    final VideoDelivery videos = mock(VideoDelivery.class);
    ticket = submit(ticket, "Pending article");
    admission.prepare();
    fail = true;
    final ManualClock clock = new ManualClock(Instant.EPOCH);
    new ReportSchedule(boards, blog, videos, admission, clock, Runnable::run).publish();
    final ReportJournal journal = new ReportJournal(store.checkout(), BOARD);
    assertThat(journal.retryAt()).contains(Instant.EPOCH.plusSeconds(60));
    admission.request();
    admission.seal();
    fail = false;
    final RestartAdmission replacement = new RestartAdmission();
    final ReportDelivery next = new ReportDelivery(tickets, settings, new ReportAssembler(prompts),
        new BlogDestination(), event -> events.add((ReportPublished) event), replacement);
    final ReportSchedule resumed = new ReportSchedule(boards,
        new BlogPublishing(boards, settings, next), videos, replacement, clock, Runnable::run);
    clock.advance(Duration.ofSeconds(59));
    resumed.publish();
    assertThat(posts).isEmpty();
    assertThat(journal.retryAt()).contains(Instant.EPOCH.plusSeconds(60));
    clock.advance(Duration.ofSeconds(1));
    resumed.publish();
    assertThat(posts).hasSize(1);
    assertThat(journal.retryAt()).isEmpty();
    assertThat(journal.attempt()).isEmpty();
  }

  private Map<String, byte[]> render() throws IOException {
    return renderer.render(posts.getLast());
  }

  private String html(Map<String, byte[]> site, String path) {
    return new String(site.get(path), StandardCharsets.UTF_8);
  }

  @Test
  void publishesDuringPreparationAndPersistsTheReceiptBeforeHandover()
      throws Exception {
    ticket = submit(ticket, "New filters");
    final BoardBaseService boards = registry();
    final CountDownLatch publishing = new CountDownLatch(1);
    final CountDownLatch release = new CountDownLatch(1);
    final ReportPublisher publisher = mock(ReportPublisher.class);
    when(publisher.publish(eq(BOARD), any())).thenAnswer(call -> {
      publishing.countDown();
      assertThat(release.await(10, TimeUnit.SECONDS)).isTrue();
      return URL;
    });
    final BlogPublishing blog = new BlogPublishing(boards, settings,
        new ReportDelivery(tickets, settings, new ReportAssembler(prompts), publisher,
            event -> events.add((ReportPublished) event), admission));
    final VideoDelivery videos = mock(VideoDelivery.class);
    final ReportSchedule schedule = new ReportSchedule(boards, blog, videos, admission);
    admission.beginPreparation();
    final FutureTask<Void> seal = new FutureTask<>(() -> {
      admission.seal();
      return null;
    });
    try {
      schedule.publish();
      assertThat(publishing.await(5, TimeUnit.SECONDS)).isTrue();
      admission.awaitPrepared();
      admission.request();
      startAndAwaitBlock(seal);
      schedule.publish();
    } finally {
      release.countDown();
    }
    seal.get(5, TimeUnit.SECONDS);
    verifyNoInteractions(videos);
    verify(boards).list();
    final ReportJournal journal = new ReportJournal(store.checkout(), BOARD);
    assertThat(journal.attempt()).isEmpty();
    assertThat(journal.published()).hasSize(1);
    final ReportDelivery replacement = new ReportDelivery(tickets, settings,
        new ReportAssembler(prompts), new BlogDestination(), event ->
            events.add((ReportPublished) event), new RestartAdmission());
    replacement.deliver(BOARD);
    assertThat(events).hasSize(1);
    assertThat(posts).isEmpty();
  }

  private static void startAndAwaitBlock(FutureTask<?> task) {
    final Thread waiter = Thread.startVirtualThread(task);
    await().pollDelay(Duration.ZERO)
        .until(() -> task.isDone() || waiter.getState() == Thread.State.WAITING);
    assertThat(task.isDone()).isFalse();
  }

  @Test
  void yoloAcceptanceProducesNoPublicArtifactsOrAnnouncements() throws IOException {
    store.allowYoloWhen(() -> true);
    final EngineChoice codex = new EngineChoice("codex", null, null);
    final TicketDraft task = new TicketDraft("Local task", "Private instructions",
        TicketPriority.MEDIUM, false, codex, codex).toBuilder().type(TicketType.YOLO).build();
    final TicketDbo local = store.tickets().createTicket(task);
    final UUID check = store.goals().add(local.id(), 0, "tester", "Read spreadsheet").id();
    final TicketDbo testing = store.tickets().saveTicket(local.toBuilder()
        .status(TicketStatus.TEST).build());
    store.testResponses().record(local.id(), check, 1, "tester", TestResult.PASSED, "Opened");
    TestResolution.ACCEPT.queue(store, local.id(), testing.version(), 1);
    delivery.deliver(BOARD);
    assertThat(new ReportJournal(store.checkout(), BOARD).pending()).isEmpty();
    assertThat(posts).isEmpty();
    assertThat(events).isEmpty();
  }

  @Test
  void dreamPostsHaveIndependentConsentRecoveryAndAnEvidenceFreeProjection() throws IOException {
    final BoardBaseService boards = mock(BoardBaseService.class);
    when(boards.boardCheckoutDirectory(BOARD)).thenReturn(store.checkout());
    final PagesBranch git = mock(PagesBranch.class);
    final GitHubPagesPublisher publisher = new GitHubPagesPublisher(boards, settings, git,
        renderer, mock(WebsiteRepository.class));
    final ReportDelivery service = new ReportDelivery(tickets, settings,
        new ReportAssembler(prompts), publisher, event -> events.add((ReportPublished) event),
        admission);
    final DreamLog journal = new DreamLog(BlogLocation.directory(store.checkout(), BOARD));
    final DreamLog disabled = new DreamLog(BlogLocation.directory(store.checkout(), BOARD), false);
    final DreamPostDbo local = new DreamPostDbo(UUID.randomUUID(), Instant.now(), Action.UPDATE,
        Kind.PRODUCT);
    disabled.append(local);
    journal.append(local);
    assertThat(journal.posts()).isEmpty();
    final DreamPostDbo post = new DreamPostDbo(UUID.randomUUID(), Instant.now(), Action.CREATE,
        Kind.LESSON);
    journal.append(post);
    journal.append(post);
    final DreamPostDbo finding = new DreamPostDbo(UUID.randomUUID(), Instant.now(), Action.UPDATE,
        Kind.PRODUCT, Optional.of("Preserve <filters> across refreshes."));
    journal.append(finding);
    when(boards.sourceCheckoutDirectory(BOARD)).thenReturn(store.checkout());
    final ReportOutbox outbox = new ReportOutbox(boards, settings);
    final List<DreamPublished> messages = new ArrayList<>();
    configure(false, true);
    service.deliver(BOARD);
    assertThat(journal.posts()).containsExactlyInAnyOrder(post, finding);
    verify(git, times(0)).publish(any(), any(), any(), any(), any());
    configure(true, true);
    doThrow(new IOException("Lost reply")).when(git).publish(any(), any(), any(), any(), any());
    assertThatThrownBy(() -> service.deliver(BOARD)).isInstanceOf(IOException.class);
    outbox.drainDreams(BOARD, messages::add);
    assertThat(messages).isEmpty();
    when(git.published(any(), any(), any(), any())).thenReturn(true);
    service.deliver(BOARD);
    assertThatThrownBy(() -> outbox.drainDreams(BOARD, event -> {
      throw new IOException("Queue unavailable");
    })).isInstanceOf(IOException.class);
    new ReportOutbox(boards, settings).drainDreams(BOARD, messages::add);
    service.reset(BOARD);
    service.deliver(BOARD);
    outbox.drainDreams(BOARD, messages::add);
    assertThat(messages).containsExactly(new DreamPublished(BOARD.id(), finding,
        URL.resolve(finding.path())));
    verify(git).publish(any(), any(), eq(Target.STANDALONE), any(), any());
    assertThat(events).isEmpty();
    final Map<String, byte[]> files = renderer.index(List.of(), journal.posts());
    assertThat(html(files, "index.html")).contains("Dreaming", post.at().toString(),
        "Added a Lesson").doesNotContain("private", "No updates yet");
    assertThat(html(files, "articles.json")).contains(finding.path(), "#dream-" + post.id());
    assertThat(html(files, "index.html")).contains("Dreaming · Accepted findings", finding.path());
    assertThat(html(files, finding.path())).contains("Preserve &lt;filters&gt; across refreshes.",
        "Product knowledge · Updated", "name=\"canai-revision\" content=\"1\"")
        .containsOnlyOnce(CREDIT)
        .doesNotContain("<filters>", post.id().toString());
  }

  @Test
  void switchesAfterLostAcknowledgementWithoutCopyingHistoryOrRetryingOldWork()
      throws Exception {
    final BoardBaseService boards = registry();
    final GitHubRepository target = new GitHubRepository("Web", "News");
    final GitRemote remote = new GitRemote(target.cloneUrl(), Optional.empty(), Optional.empty());
    when(boards.blogRemote(target)).thenReturn(remote);
    final BlogSettingsDbo original = settings.blog(BOARD).toBuilder().integrated(true).build();
    when(settings.blog(BOARD)).thenReturn(original);
    final BlogSettingsDbo selected = original.toBuilder()
        .separateRepository(Optional.of(target.cloneUrl())).build();
    doAnswer(call -> {
      when(settings.blog(BOARD)).thenReturn(selected);
      return null;
    }).when(settings).savePublishing(BOARD, selected);
    ticket = submit(ticket, "Old article");
    final Path root = BlogLocation.directory(store.checkout(), BOARD);
    final DreamLog oldLog = new DreamLog(root);
    final DreamPostDbo old = new DreamPostDbo(UUID.randomUUID(), Instant.now(), Action.UPDATE,
        Kind.PRODUCT);
    oldLog.append(old);
    fail = true;
    final BlogPublishing blog = new BlogPublishing(boards, settings, delivery);
    assertThatThrownBy(() -> blog.scheduled(BOARD, Clock.systemUTC()))
        .isInstanceOf(IOException.class);
    confirmedRemotely = true;
    blog.save(BOARD, true, true, false, Optional.empty(), selected.separateRepository(),
        HomepageLink.SOURCE, "");
    assertThat(events).extracting(ReportPublished::ticket).containsExactly(ticket.id());
    final ReportJournal originalJournal = new ReportJournal(store.checkout(), BOARD);
    assertThat(originalJournal.retryAt()).isPresent();
    assertThat(originalJournal.attempt()).isEmpty();
    record(TestResult.FAILED);
    TestResolution.FIX.queue(store, ticket.id(), ticket.version(), 1);
    ticket = submit(store.tickets().find(ticket.id()).orElseThrow(), "Later correction");
    record(TestResult.PASSED);
    assertThat(originalJournal.entries(ticket.id())).hasSize(1);
    final TicketDbo fresh = submit(draft(), "New article");
    final DreamLog log = new DreamLog(root, true, selected.separateRepository());
    log.append(old);
    final DreamPostDbo finding = new DreamPostDbo(UUID.randomUUID(), Instant.now(), Action.UPDATE,
        Kind.PRODUCT, Optional.of("New finding"));
    log.append(finding);
    assertThat(log.posts()).containsExactly(finding);
    assertThat(oldLog.posts()).containsExactly(old);
    final PagesBranch git = mock(PagesBranch.class);
    final WebsiteRepository website = mock(WebsiteRepository.class);
    final Path site = BlogLocation.destination(root, selected.separateRepository()).resolve("site");
    when(git.pendingBuild(site)).thenReturn(Optional.of("new-revision"));
    final List<Map<String, byte[]>> updates = new ArrayList<>();
    doAnswer(call -> updates.add(call.getArgument(4))).when(git)
        .publish(eq(site), eq(remote), eq(Target.INTEGRATED), any(), any());
    final ReportDelivery next = new ReportDelivery(tickets, settings, new ReportAssembler(prompts),
        new GitHubPagesPublisher(boards, settings, git, renderer, website),
        event -> events.add((ReportPublished) event), new RestartAdmission());
    new BlogPublishing(boards, settings, next).scheduled(BOARD, Clock.systemUTC());
    verify(git).initialize(eq(site), eq(remote), any(), eq(false));
    verify(website).requestBuild(target, "new-revision");
    verify(boards, times(0)).publicationRemote(BOARD);
    verify(git, times(0)).published(any(), any(), any(), any());
    assertThat(updates).hasSize(2).allSatisfy(files -> {
      assertThat(html(files, "index.html")).contains("New finding")
          .doesNotContain(ticket.id().value(), old.id().toString());
      assertThat(html(files, "articles.json")).doesNotContain(ticket.id().value());
    });
    final String folder = BlogLocation.folder(fresh.id(), true);
    assertThat(updates.getLast()).containsKeys(folder + fresh.id() + ".html",
        folder + fresh.id() + "-1-0.png", finding.path());
    assertThat(html(updates.getLast(), "articles.json")).contains(fresh.id().value());
    assertThat(events.getLast().articleUrl())
        .hasToString("https://web.github.io/News/devblog/" + folder + fresh.id() + ".html");
    assertThat(originalJournal.retryAt()).isPresent();
  }

  @Test
  void unconfirmedAttemptRemainsEligibleOnNewSite() throws Exception {
    final BoardBaseService boards = registry();
    ticket = submit(ticket, "Pending");
    fail = true;
    assertThatThrownBy(() -> delivery.deliver(BOARD)).isInstanceOf(IOException.class);
    final Optional<String> separate = Optional.of("https://github.com/Web/News.git");
    final BlogPublishing blog = new BlogPublishing(boards, settings, delivery);
    blog.save(BOARD, true, true, false, Optional.empty(), separate, HomepageLink.SOURCE, "");
    final BlogSettingsDbo changed = settings.blog(BOARD).toBuilder()
        .separateRepository(separate).build();
    when(settings.blog(BOARD)).thenReturn(changed);
    fail = false;
    blog.deliver(BOARD);
    assertThat(posts).hasSize(1);
    assertThat(posts.getFirst().article().path()).isEqualTo(ticket.id() + ".html");
    assertThat(BlogLocation.videoArticle(store.checkout(), BOARD, changed, ticket.id()))
        .hasToString("https://web.github.io/News/" + ticket.id() + ".html");
  }

  @Test
  void initializesBeforeTestingAndRetriesOnlyTheBuildAfterPublication() throws IOException {
    final BoardBaseService boards = mock(BoardBaseService.class);
    when(boards.boardCheckoutDirectory(BOARD)).thenReturn(store.checkout());
    final PagesBranch git = mock(PagesBranch.class);
    final WebsiteRepository website = mock(WebsiteRepository.class);
    final GitHubPagesPublisher publisher =
        new GitHubPagesPublisher(boards, settings, git, renderer, website);
    final BlogPublishing publishing = new BlogPublishing(boards, settings,
        new ReportDelivery(tickets, settings, new ReportAssembler(prompts), publisher,
            event -> events.add((ReportPublished) event), admission));
    final String base = "https://news.example.org/updates/";
    when(settings.blog(BOARD)).thenReturn(new BlogSettingsDbo(BOARD.gitPath(), true, true,
        true, Optional.of(base)));
    when(git.pendingBuild(any())).thenReturn(Optional.of("initial"))
        .thenReturn(Optional.of("article")).thenReturn(Optional.of("article"))
        .thenReturn(Optional.empty());
    doThrow(new GitHubAppException("offline")).doNothing()
        .when(website).requestBuild(any(), eq("article"));
    publishing.deliver(BOARD);
    verify(git).initialize(any(), any(), any(), eq(false));
    verify(website).requestBuild(any(), eq("initial"));
    assertThat(html(renderer.empty(), "index.html")).contains("No updates yet");
    assertThat(events).isEmpty();

    ticket = submit(ticket, "First post");
    assertThatThrownBy(() -> publishing.deliver(BOARD)).isInstanceOf(WebsiteBuildException.class);
    assertThat(publishing.status(BOARD)).contains("published", "unconfirmed");
    publishing.deliver(BOARD);
    publishing.deliver(BOARD);
    assertThat(publishing.status(BOARD)).contains("accepted", "deployment status");
    publishing.save(BOARD, true, true, true, Optional.of(base), Optional.empty(),
        HomepageLink.SOURCE, "");
    publishing.deliver(BOARD);
    assertThat(publishing.status(BOARD)).contains("No new website build");
    verify(git).publish(any(), any(), eq(Target.INTEGRATED), any(), any());
    verify(website, times(2)).requestBuild(any(), eq("article"));
    verify(git).requested(any(), eq("article"));
    assertThat(events).hasSize(1);
    final String folder = base + BlogLocation.folder(ticket.id(), true);
    assertThat(events.getFirst().articleUrl())
        .isEqualTo(URI.create(folder + ticket.id() + ".html"));
    assertThat(events.getFirst().screenshot())
        .contains(URI.create(folder + ticket.id() + "-1-0.png"));
  }

  @Test
  void standalonePublishesAtOriginalUrlWithoutSetupOrDispatch() throws IOException {
    final BoardBaseService boards = mock(BoardBaseService.class);
    when(boards.boardCheckoutDirectory(BOARD)).thenReturn(store.checkout());
    final PagesBranch git = mock(PagesBranch.class);
    final WebsiteRepository website = mock(WebsiteRepository.class);
    final GitHubPagesPublisher publisher =
        new GitHubPagesPublisher(boards, settings, git, renderer, website);
    final ReportDelivery standalone = new ReportDelivery(tickets, settings,
        new ReportAssembler(prompts), publisher, event -> events.add((ReportPublished) event),
        admission);
    standalone.deliver(BOARD);
    ticket = submit(ticket, "First post");
    standalone.deliver(BOARD);
    verify(git).publish(any(), any(), eq(Target.STANDALONE), any(), any());
    verify(git, times(0)).initialize(any(), any(), any(), eq(false));
    verify(website, times(0)).requestBuild(any(), any());
    assertThat(events.getFirst().articleUrl())
        .hasToString("https://team.github.io/app/" + ticket.id() + ".html");
  }

  private YouTubeSettings connect(BoardBaseService boards, YouTubeApi api) throws IOException {
    Files.writeString(root.resolve("youtube-client.yml"), """
        clientId: client
        clientSecret: private
        redirectUri: http://localhost/r/team/settings/youtube/callback
        """);
    when(api.exchange(any(), any(), any())).thenReturn(new YouTubeApi.Grant("access", "refresh"));
    when(api.refresh(any(), eq("refresh"))).thenReturn("access");
    when(api.channel("access")).thenReturn(new Channel("channel", "Team"));
    final YouTubeSettings youtube = new YouTubeSettings(boards, settings, api);
    youtube.connect(BOARD, "code", "verifier", youtube.client(BOARD).orElseThrow().revision());
    youtube.enable(BOARD, youtube.view(BOARD).authorization().orElseThrow(),
        new UploadOptions("{caption}", "Demo {iteration}", "unlisted", false, true));
    return youtube;
  }

  @Test
  void waitsForTheFirstVideoWithoutDelayingArticlesOrOtherTickets() throws Exception {
    final BoardBaseService boards = registry();
    final YouTubeApi api = mock(YouTubeApi.class);
    final YouTubeSettings youtube = connect(boards, api);
    when(api.begin(eq("access"), any(), anyInt()))
        .thenReturn(URI.create("https://example.test/session"));
    when(api.send(eq("access"), any(), any(), eq(0)))
        .thenReturn(new Progress(Optional.of("first_video"), 0, 0));
    video = true;
    ticket = submit(ticket, "Using filters");
    delivery.deliver(BOARD);
    assertThat(posts).hasSize(1);
    final List<ReportPublished> ready = new ArrayList<>();
    final ReportOutbox outbox = new ReportOutbox(boards, settings);
    outbox.drain(BOARD, ready::add);
    assertThat(ready).isEmpty();
    record(TestResult.PASSED);
    video = false;
    final TicketDbo other = submit(draft(), "Another feature");
    delivery.deliver(BOARD);
    outbox.drain(BOARD, ready::add);
    assertThat(ready).extracting(ReportPublished::ticket).containsExactly(other.id());

    final DiscordFixture discord = new DiscordFixture();
    try (final AnnotationConfigApplicationContext context =
        new AnnotationConfigApplicationContext()) {
      final DeliveryFixture fixture = new DeliveryFixture(context,
          new CanaiRuntimeDirectory("", root.toString()), boards, admission, Clock.systemUTC(),
          discord.provider());
      final BoardSettingsDbo enabled = settings.boardOverrides(BOARD);
      when(fixture.boardSettings.boardOverrides(BOARD)).thenReturn(enabled);
      context.refresh();
      fixture.settings.save("team", new Destination(UUID.randomUUID(), "News", "Discord", true,
          Subscriptions.builder().publication(true).approval(true).build()), Optional.empty(),
          new Access("123456789012345678", "fixture"), false);
      fixture.poll();
      assertThat(discord.requests()).isEmpty();
      new VideoDelivery(youtube, api, ignored -> {}).deliver(BOARD);
      for (int id = 101; id <= 104; id++) {
        discord.reply(200, "{\"id\":\"" + id + "\"}");
      }
      fixture.poll();
      delivery.deliver(BOARD);
      fixture.poll();
      assertThat(discord.requests()).hasSize(4);
      assertThat(discord.body(0).at("/embeds/0/url").asText())
          .isEqualTo("https://www.youtube.com/watch?v=first_video");
      assertThat(discord.body(1).toString()).contains("Using filters").doesNotContain("youtube");
      assertThat(discord.body(2).at("/message_reference/message_id").asText()).isEqualTo("101");
    }
  }

  @Test
  void linksLateVideosToTheirOwnIterationsWithoutReannouncing() throws Exception {
    when(settings.blog(BOARD)).thenReturn(new BlogSettingsDbo(BOARD.gitPath(), true, true,
        true, Optional.of("https://project.example.org/devblog/")).toBuilder()
        .separateRepository(Optional.of("https://github.com/web/news.git")).build());
    final YouTubeApi api = mock(YouTubeApi.class);
    final YouTubeSettings youtube = connect(registry(), api);
    final List<Object> changes = new ArrayList<>();
    final VideoDelivery uploads = new VideoDelivery(youtube, api, changes::add);
    final List<Upload> metadata = new ArrayList<>();
    when(api.begin(eq("access"), any(), anyInt())).thenAnswer(call -> {
      metadata.add(call.getArgument(1));
      return URI.create("https://example.test/session");
    });
    when(api.send(eq("access"), any(), any(), eq(0)))
        .thenReturn(new Progress(Optional.of("first_video"), 0, 0))
        .thenReturn(new Progress(Optional.of("fixed_video"), 0, 0));
    video = true;
    ticket = submit(ticket, "Using filters");
    final String article = BlogLocation.folder(ticket.id(), true) + ticket.id() + ".html";
    delivery.deliver(BOARD);
    assertThat(html(render(), article)).doesNotContain("youtube.com")
        .contains("../../blog.css", "../../index.html", ticket.id() + "-1-0.png");
    assertThat(html(render(), "index.html")).contains(article);
    assertThat(html(render(), "articles.json")).contains(article, "Using filters")
        .doesNotContain("private", "timing", "goals", "board", "exchange");
    uploads.deliver(BOARD);
    assertThat(changes).containsExactly(new ReportReady(BOARD));
    fail = true;
    assertThatThrownBy(() -> delivery.deliver(BOARD)).isInstanceOf(IOException.class);
    fail = false;
    delivery.deliver(BOARD);
    assertThat(html(render(), article)).contains("watch?v=first_video");
    assertThat(events).hasSize(1);
    record(TestResult.FAILED);
    TestResolution.FIX.queue(store, ticket.id(), ticket.version(), 1);
    ticket = submit(store.tickets().find(ticket.id()).orElseThrow(), "Clearing filters");
    uploads.deliver(BOARD);
    delivery.deliver(BOARD);
    record(TestResult.PASSED);
    uploads.deliver(BOARD);
    delivery.deliver(BOARD);
    assertThat(changes).containsExactly(new ReportReady(BOARD), new ReportReady(BOARD));
    assertThat(html(render(), article)).containsSubsequence("Using filters", "watch?v=first_video",
        "Clearing filters", "watch?v=fixed_video").doesNotContain("private", "refresh");
    assertThat(html(render(), "articles.json")).containsOnlyOnce(article)
        .contains("Clearing filters").doesNotContain("Using filters");
    youtube.disconnect(BOARD, youtube.view(BOARD).authorization().orElseThrow());
    fail = true;
    assertThatThrownBy(() -> delivery.deliver(BOARD)).isInstanceOf(IOException.class);
    confirmedRemotely = true;
    delivery.deliver(BOARD);
    delivery.deliver(BOARD);
    assertThat(new ReportJournal(store.checkout(), BOARD).pending())
        .extracting(event -> event.post().orElseThrow().excitement())
        .containsExactly(Excitement.EXCITING, Excitement.UNEXCITING, Excitement.UNEXCITING);
    assertThat(metadata).containsExactly(new Upload("Using filters",
        "Demo 1\n\nhttps://project.example.org/devblog/" + article, "unlisted", false, true),
        new Upload("Clearing filters",
            "Demo 2\n\nhttps://project.example.org/devblog/" + article, "unlisted", false, true));
    verify(api, times(2)).send(any(), any(), any(), anyInt());
    assertThat(events).extracting(ReportPublished::status)
        .containsExactly(Status.TESTING, Status.RESUBMITTED, Status.APPROVED);
    assertThat(events.getFirst().post().orElseThrow().video()).isEmpty();
    final BlogPost correction = events.get(1).post().orElseThrow();
    assertThat(correction.video())
        .contains(URI.create("https://www.youtube.com/watch?v=fixed_video"));
    assertThat(correction.body()).contains("Clearing filters").doesNotContain("Using filters");
    assertThat(correction.images()).containsExactly(ticket.id() + "-2-0.png");
  }

  @Test
  void keepsLegacyFlatLinksWhenAddingMonthlyPosts() throws IOException {
    ticket = submit(ticket, "Before migration");
    delivery.deliver(BOARD);
    final String legacy = ticket.id() + ".html";
    final Path path = ReportJournal.directory(store.checkout(), BOARD)
        .resolve("published").resolve(ticket.id() + ".yml");
    Files.writeString(path, Files.readString(path).replace("monthly: false", ""));
    final BlogSettingsDbo blog = settings.blog(BOARD).toBuilder().integrated(true).build();
    when(settings.blog(BOARD)).thenReturn(blog);
    assertThat(BlogLocation.videoArticle(store.checkout(), BOARD, blog, ticket.id()))
        .hasToString("https://team.github.io/app/devblog/" + legacy);
    record(TestResult.PASSED);
    delivery.deliver(BOARD);
    assertThat(html(render(), legacy)).containsOnlyOnce(CREDIT);
    final TicketDbo next = submit(draft(), "After migration");
    delivery.deliver(BOARD);
    final String monthly = BlogLocation.folder(next.id(), true) + next.id() + ".html";
    final Map<String, byte[]> files = render();
    assertThat(files).doesNotContainKey(legacy);
    assertThat(html(files, monthly)).containsOnlyOnce(CREDIT);
    assertThat(html(files, "index.html")).contains(legacy, monthly).doesNotContain("Created with");
    assertThat(html(files, "articles.json")).containsOnlyOnce(legacy).contains(monthly);
  }

  @Test
  void onlyPublicReportImagesReachTheBlogForSequentialWork() throws Exception {
    final TicketDraft draft = filters().toBuilder().type(TicketType.SEQUENTIAL)
        .text("Check filters\n## Ordered subtasks\nMenu").build();
    final TicketDbo sequential = store.register(draft, List.of(), List.of("Menu"), List.of(),
        "private tester");
    final TicketId id = sequential.id();
    final SubtaskProgressDbo state = store.subtasks().progress(id);
    final SubtaskWorkflow flow = new SubtaskWorkflow(List.of("Menu"));
    ImageIO.write(new BufferedImage(80, 40, BufferedImage.TYPE_INT_RGB), "png",
        root.resolve("media-1.png").toFile());
    final Verified image = new Verified(new SubtaskImage("media-1.png", UUID.randomUUID(),
        "private menu"), ReportScreenshot.read(root,
            new ImplementationReport.Image("media-1.png", "private menu")));
    store.subtasks().record(state, flow.committed(state.toBuilder().affected(1)
        .checks("private checks").build(), SOURCE), 1, "Completed", "private checks", SOURCE,
        List.of(image));
    submit(sequential, "Public summary");
    delivery.deliver(BOARD);
    final Map<String, byte[]> assets = render();
    assertThat(html(assets, id + ".html")).contains("Filter menu").doesNotContain("private");
    assertThat(assets.keySet().stream().filter(name -> name.endsWith(".png")))
        .containsExactly(id + "-1-0.png");
  }

  @Test
  void freezesDetailsAndPreservesEvidenceAcrossFailuresReworkApprovalAndHistory() throws Exception {
    ticket = submit(ticket, "Initial filter");
    final TicketId id = ticket.id();
    delivery.deliver(BOARD);
    final Map<String, byte[]> first = render();
    assertThat(html(first, "index.html")).contains("Better &lt;filters&gt;", id + ".html");
    assertThat(html(first, id + ".html")).contains("Initial filter", "Not tested", "Filter menu",
        "Open &lt;menu&gt;", "In testing", id + "-details.html", "&lt;script&gt;")
        .containsOnlyOnce(CREDIT)
        .containsSubsequence("<footer>", "All updates", CREDIT, "Back to top", "</footer>")
        .contains("<details class=\"update\"", "<summary")
        .doesNotContain("<script>", "private", " open");
    assertThat(first.get(id + "-1-0.png")).isNotEmpty();
    assertThat(html(first, id + "-details.html")).contains("Resource wait", "250 ms", "5.0 s")
        .doesNotContain("private", "Created with");
    configure(true, false);
    record(TestResult.BLOCKED);
    fail = true;
    assertThatThrownBy(() -> delivery.deliver(BOARD)).isInstanceOf(IOException.class);
    assertThat(events).hasSize(1);
    record(TestResult.FAILED);
    TestResolution.FIX.queue(store, id, ticket.version(), 1);
    ticket = submit(store.tickets().find(id).orElseThrow(), "Corrected filter");
    fail = false;
    delivery.deliver(BOARD);
    record(TestResult.PASSED);
    delivery.deliver(BOARD);
    ticket = store.tickets().saveTicket(ticket.toBuilder().ready(true).build());
    delivery.deliver(BOARD);
    close(ticket);
    delivery.deliver(BOARD);
    delivery.deliver(BOARD);
    assertThat(events).extracting(ReportPublished::status).containsExactly(Status.TESTING,
        Status.RESUBMITTED, Status.APPROVED, Status.ARCHIVED);
    assertThat(events.getFirst().type()).isEqualTo(Type.PUBLISHED);
    assertThat(events.getLast().type()).isEqualTo(Type.REPUBLISHED);
    assertThat(events).extracting(ReportPublished::articleUrl).containsOnly(URL);
    assertThat(posts).extracting(post -> post.article().published())
        .containsOnly(posts.getFirst().article().published());
    final Map<String, byte[]> updated = render();
    assertThat(html(updated, id + ".html")).containsSubsequence("Initial filter", "Not tested",
        "Blocked", "Rejected", "Failed", "Sent back for correction", "Corrected filter",
        "Resubmitted for testing", "Passed", "In history")
        .doesNotContain("Ready for history")
        .containsOnlyOnce(CREDIT)
        .containsOnlyOnce("Corrected filter").contains(id + "-details.html")
        .doesNotContain("private", " open");
    final TicketDbo another = submit(draft(), "Next feature");
    delivery.deliver(BOARD);
    configure(true, true);
    store.goals().addFirstTestGoal(another.id(), 1, "private tester", "New goal");
    delivery.deliver(BOARD);
    final Map<String, byte[]> latest = render();
    assertThat(latest).doesNotContainKeys(another.id() + "-details.html", id + ".html");
    assertThat(html(latest, another.id() + ".html")).doesNotContain("-details.html");
    assertThat(html(latest, "index.html"))
        .containsSubsequence(another.id() + ".html", id + ".html");
  }

  @Test
  void replaysOnlyConfirmedPublicEvidenceUntilTheConsumerPersistsIt() throws IOException {
    final BoardBaseService boards = mock(BoardBaseService.class);
    when(boards.sourceCheckoutDirectory(BOARD)).thenReturn(store.checkout().resolveSibling("src"));
    when(boards.boardCheckoutDirectory(BOARD)).thenReturn(store.checkout());
    final ReportOutbox replay = new ReportOutbox(boards, settings);
    ticket = submit(ticket, "Public filter");
    fail = true;
    assertThatThrownBy(() -> delivery.deliver(BOARD)).isInstanceOf(IOException.class);
    final BlogReceipts log = new BlogReceipts(store.checkout(), BOARD);
    assertThat(log.history(ticket.id())).isEmpty();
    replay.drain(BOARD, events::add);
    assertThat(events).isEmpty();
    confirmedRemotely = true;
    delivery.deliver(BOARD);
    assertThatThrownBy(() -> replay.drain(BOARD, event -> {
      throw new IOException("Queue unavailable");
    })).isInstanceOf(IOException.class);
    fail = false;
    record(TestResult.PASSED);
    delivery.deliver(BOARD);
    final List<ReportPublished> recovered = new ArrayList<>();
    new ReportOutbox(boards, settings).drain(BOARD, recovered::add);
    replay.drain(BOARD, recovered::add);
    assertThat(recovered).containsExactlyElementsOf(events).hasSize(2);
    final List<BlogReceiptDbo> receipts = log.history(ticket.id());
    assertThat(receipts).extracting(BlogReceiptDbo::revision)
        .containsExactlyInAnyOrder(1, 2);
    assertThat(receipts).allSatisfy(receipt -> {
      assertThat(receipt.article()).contains(URL);
      assertThat(receipt.body()).contains("Public filter").doesNotContain("private");
    });
    assertThat(recovered.getFirst().title()).isEqualTo("Better <filters>");
    assertThat(recovered.getFirst().excerpt()).isEqualTo("Public filter");
    assertThat(recovered.getFirst().screenshot()).contains(URL.resolve(ticket.id() + "-1-0.png"));
    final BlogPost post = recovered.getFirst().post().orElseThrow();
    assertThat(post.body()).isEqualTo("Public filter\n\nChoose <script> & save.");
    assertThat(post.video()).isEmpty();
    when(boards.find(BOARD.id())).thenReturn(Optional.of(BOARD));
    final BlogScreenshots previews = new BlogScreenshots(boards);
    final Path site = Files.createDirectories(BlogLocation.site(store.checkout(), BOARD));
    final String name = post.images().getFirst();
    final byte[] png = render().get(name);
    Files.write(site.resolve(name), png);
    assertThat(previews.png(post).orElseThrow()).isEqualTo(png);
    Files.writeString(site.resolve(name), "changed");
    assertThat(previews.png(post)).isEmpty();
    assertThat(recovered.getLast().previousStatus()).contains(Status.TESTING);
    assertThat(recovered.toString()).doesNotContain("private");
    assertThat(html(render(), ticket.id() + ".html"))
        .contains("name=\"canai-revision\" content=\"2\"");
  }

  @Test
  void recoversLostAcknowledgementBeforePublishingLaterEvidence() throws Exception {
    ticket = submit(ticket, "First");
    fail = true;
    assertThatThrownBy(() -> delivery.deliver(BOARD)).isInstanceOf(IOException.class);
    configure(true, false);
    confirmedRemotely = true;
    delivery.deliver(BOARD);
    delivery.deliver(BOARD);
    assertThat(events).extracting(ReportPublished::type).containsExactly(Type.PUBLISHED);
    assertThat(posts).isEmpty();
    fail = false;
    store.testResponses().approve(ticket.id(), 1, "private tester", Optional.empty());
    delivery.deliver(BOARD);
    assertThat(events).extracting(ReportPublished::type)
        .containsExactly(Type.PUBLISHED, Type.REPUBLISHED);
    assertThat(posts.getFirst().article().status()).isEqualTo(Status.APPROVED);
    assertThat(posts.getFirst().details()).isPresent();
  }

  @Test
  void noPublicationWithoutVerifiedCheckpointAndNoRollbackOnCaptureFailure() throws Exception {
    store.tickets().saveTicket(ticket.toBuilder().status(TicketStatus.TEST).build());
    delivery.deliver(BOARD);
    assertThat(events).isEmpty();
    Files.writeString(ReportJournal.directory(store.checkout(), BOARD), "unavailable");
    ticket = submit(draft(), "Second");
    assertThat(store.metadata(ticket.id()).status()).isEqualTo(TicketStatus.TEST);
    assertThat(events).isEmpty();
  }

  @Test
  void onlyVerifiedRevertAnnouncesWithdrawalWithExplicitReplacement() throws Exception {
    ticket = submit(ticket, "Filter");
    record(TestResult.FAILED);
    final TicketId id = ticket.id();
    final TicketId other = draft().id();
    TestResolution.REVERT.queue(store, id, ticket.version(), 1, Optional.of(other));
    delivery.deliver(BOARD);
    assertThat(html(render(), id + ".html")).contains("Revert pending")
        .doesNotContain("Withdrawn", other.value());
    final MergeRefs refs = new MergeRefs("ticket", TESTED, "test", TARGET, Optional.empty());
    store.merges().edit(id, TicketMergeDbo.key(id), row -> row.toBuilder()
        .inputs(Optional.of(refs)).verified(Optional.of(SOURCE)).build());
    close(store.tickets().find(id).orElseThrow());
    delivery.deliver(BOARD);
    assertThat(html(render(), id + ".html")).contains("Withdrawn", other.value());
    assertThat(events.getLast().status()).isEqualTo(Status.WITHDRAWN);
  }

  @Test
  void optOutAndGenericCompletionCannotAnnounceWithdrawal() throws Exception {
    configure(false, true);
    ticket = submit(ticket, "Private");
    delivery.deliver(BOARD);
    configure(true, false);
    delivery.deliver(BOARD);
    assertThat(events).isEmpty();
    record(TestResult.FAILED);
    close(ticket);
    delivery.deliver(BOARD);
    assertThat(events).extracting(ReportPublished::status).containsExactly(Status.REJECTED);
  }

  private void close(TicketDbo input) {
    store.tickets().saveTicket(input.toBuilder().ready(false).status(TicketStatus.DONE)
        .ticketSubState(Optional.empty()).build());
  }
}
