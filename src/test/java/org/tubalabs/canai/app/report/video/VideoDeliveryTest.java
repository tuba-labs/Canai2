package org.tubalabs.canai.app.report.video;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.report.video.webm.VideoFixture;
import org.tubalabs.canai.app.report.video.webm.WebmRecording;
import org.tubalabs.canai.app.settings.BlogSettingsDbo;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.youtube.YouTubeApi;
import org.tubalabs.canai.integration.youtube.YouTubeApi.Channel;
import org.tubalabs.canai.integration.youtube.YouTubeApi.Progress;

class VideoDeliveryTest {
  private static final URI SESSION = URI.create("https://example.test/upload");
  private static final TicketId ID = new TicketId("CA-261220-W6968C");
  private static final BoardBaseDbo BOARD = new BoardBaseDbo("team", "Team",
      "https://github.com/team/app.git", null);
  private static final Progress SUCCESS = new Progress(Optional.of("abcdefghijk"), 0, 0);
  private final UUID exchange = UUID.randomUUID();
  private final YouTubeApi api = mock(YouTubeApi.class);
  private final BoardBaseService boards = mock(BoardBaseService.class);
  private final BoardSettingsManager settings = mock(BoardSettingsManager.class);
  private final YouTubeSettings youtube = new YouTubeSettings(boards, settings, api);
  private final UUID authorization = UUID.randomUUID();
  @TempDir
  Path root;
  private VideoStore store;
  private VideoCapture capture;

  @BeforeEach
  void setup() throws IOException {
    final Path checkout = Files.createDirectory(root.resolve("board"));
    when(boards.sourceCheckoutDirectory(BOARD)).thenReturn(checkout);
    when(settings.boardOverrides(BOARD)).thenReturn(BoardSettingsDbo.builder()
        .publishBlog(true).build());
    store = youtube.store(BOARD);
    final Channel channel = new Channel("channel", "Example");
    Files.writeString(root.resolve("youtube-client.yml"), """
        clientId: fixture
        clientSecret: secret
        redirectUri: http://localhost/r/team/settings/youtube/callback
        """);
    store.save(new YouTubeSettingsDbo(BOARD.gitPath(), authorization, channel, "secret",
        true, UploadOptions.defaults(), Instant.now()));
    capture = new VideoCapture(BOARD, checkout);
    when(api.refresh(any(), eq("secret"))).thenReturn("token");
    when(api.channel("token")).thenReturn(channel);
    when(api.begin(eq("token"), any(), anyInt())).thenReturn(SESSION);
    when(api.send(eq("token"), eq(SESSION), any(), eq(0))).thenThrow(new IOException());
  }

  private void stage() throws IOException {
    Files.write(root.resolve("demo.webm"), VideoFixture.clip());
    capture.stage(root, root, ID, exchange, 1, Optional.of("New filters"));
    assertThat(root.resolve("demo.webm")).doesNotExist();
    assertThat(store.job(exchange)).isPresent();
  }

  @Test
  void protectsTheConnectedClientAndVerifiesRotationsBeforeWriting() throws IOException {
    final YouTubeSettings.ClientView client = youtube.client(BOARD).orElseThrow();
    final String url = client.redirectUri().toString();
    final Optional<UUID> revision = Optional.of(client.revision());
    final Path file = root.resolve("youtube-client.yml");
    final String original = Files.readString(file);
    assertThrows(IllegalArgumentException.class, () -> youtube.configure(BOARD, revision,
        "other.apps.googleusercontent.com", "other-secret", url));
    when(api.refresh(any(), any())).thenThrow(new IOException("private-detail"))
        .thenReturn("token");
    final IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
        () -> youtube.configure(BOARD, revision, "fixture", "replacement", url));
    assertThat(failure).hasMessageNotContaining("private-detail").hasNoCause();
    assertThat(Files.readString(file)).isEqualTo(original);
    youtube.configure(BOARD, revision, "fixture", "replacement", url);
    assertThat(store.client().clientSecret()).isEqualTo("replacement");
    assertThat(youtube.view(BOARD).authorization()).contains(authorization);
    assertThat(youtube.view(BOARD).enabled()).isTrue();
    assertThrows(IllegalArgumentException.class, () -> youtube.configure(BOARD, revision,
        "fixture", "stale", url));
    assertThat(store.client().clientSecret()).isEqualTo("replacement");
  }

  private void testing(boolean blog) {
    capture.testing(ID, 1, exchange,
        new BlogSettingsDbo(BOARD.gitPath(), blog, false, false, Optional.empty()));
  }

  private void retry() throws IOException {
    final VideoJobDbo job = store.job(exchange).orElseThrow();
    assertThat(job.session()).contains(SESSION);
    store.save(job.toBuilder().retry(Instant.EPOCH).build());
    new VideoDelivery(youtube, api, ignored -> {}).deliver(BOARD);
  }

  private PublicationVideo publication() throws IOException {
    return PublicationVideo.read(boards.sourceCheckoutDirectory(BOARD), BOARD, ID, 1, exchange);
  }

  @Test
  void onlyActiveMatchingUploadsDelayPublicationMessages() throws IOException {
    stage();
    assertThat(publication().pending()).isFalse();
    testing(true);
    final VideoJobDbo job = store.job(exchange).orElseThrow();
    assertThat(publication().pending()).isTrue();
    youtube.disable(BOARD, authorization);
    assertThat(publication().pending()).isFalse();
    youtube.enable(BOARD, authorization, UploadOptions.defaults());
    store.save(job.toBuilder().held(true).build());
    assertThat(publication().pending()).isFalse();
    store.save(job.toBuilder().created(Instant.EPOCH).build());
    assertThat(publication().pending()).isFalse();
    store.save(job.toBuilder().authorization(UUID.randomUUID()).build());
    assertThat(publication().pending()).isFalse();
    store.save(job.toBuilder().iteration(2).build());
    assertThat(publication().pending()).isFalse();
    store.save(job);
    store.save(new VideoLinkDbo(exchange, ID, 1, "first_video", Instant.now()));
    assertThat(publication().pending()).isFalse();
    assertThat(publication().url())
        .contains(URI.create("https://www.youtube.com/watch?v=first_video"));
    store.save(new VideoLinkDbo(exchange, ID, 2, "fixed_video", Instant.now()));
    assertThat(publication().url()).isEmpty();
  }

  @Test
  void recoversLostReceiptAfterRestartWithoutResendingOrPublishingEarly() throws IOException {
    stage();
    new VideoDelivery(youtube, api, ignored -> {}).deliver(BOARD);
    verify(api, never()).begin(any(), any(), anyInt());
    testing(true);
    new VideoDelivery(youtube, api, ignored -> {}).deliver(BOARD);
    assertThat(youtube.view(BOARD).pending().getFirst()).contains("Retrying");
    assertThat(publication().pending()).isTrue();
    when(api.probe(eq("token"), eq(SESSION), anyInt())).thenReturn(SUCCESS);
    retry();
    assertThat(store.link(exchange).video()).isEqualTo("abcdefghijk");
    assertThat(publication().url())
        .contains(URI.create("https://www.youtube.com/watch?v=abcdefghijk"));
    assertThat(store.job(exchange)).isEmpty();
    testing(true);
    new VideoDelivery(youtube, api, ignored -> {}).deliver(BOARD);
    verify(api).begin(any(), any(), anyInt());
    verify(api).send(any(), any(), any(), anyInt());
  }

  @Test
  void resumesOnlyAtConfirmedOffsetAfterDisableAndReenable() throws IOException {
    stage();
    testing(true);
    new VideoDelivery(youtube, api, ignored -> {}).deliver(BOARD);
    youtube.disable(BOARD, authorization);
    retry();
    verify(api, never()).probe(any(), any(), anyInt());
    youtube.enable(BOARD, authorization, UploadOptions.defaults());
    when(api.probe(eq("token"), eq(SESSION), anyInt()))
        .thenReturn(new Progress(Optional.empty(), 99, 0));
    when(api.send(eq("token"), eq(SESSION), any(), eq(99))).thenReturn(SUCCESS);
    retry();
    assertThat(store.linked(exchange)).isTrue();
    verify(api).begin(any(), any(), anyInt());
  }

  @Test
  void expiresAmbiguousSessionsWithoutStartingOver() throws IOException {
    stage();
    testing(true);
    new VideoDelivery(youtube, api, ignored -> {}).deliver(BOARD);
    when(api.probe(any(), any(), anyInt())).thenThrow(new YouTubeApi.ExpiredSession());
    retry();
    retry();
    assertThat(store.job(exchange).orElseThrow().held()).isTrue();
    verify(api).probe(any(), any(), anyInt());
    verify(api).begin(any(), any(), anyInt());
  }

  @Test
  void rejectsOtherRepositoriesAndChannelsAndDisabledBlog() throws IOException {
    stage();
    testing(false);
    assertThat(store.job(exchange)).isEmpty();
    final BoardBaseDbo other = BOARD.toBuilder().gitPath("https://github.com/team/two").build();
    assertThat(new VideoStore(root.resolve("board"), other).settings()).isEmpty();
    stage();
    testing(true);
    when(api.channel("token")).thenReturn(new Channel("other", "Other"));
    new VideoDelivery(youtube, api, ignored -> {}).deliver(BOARD);
    verify(api, never()).begin(any(), any(), anyInt());
    youtube.disconnect(BOARD, authorization);
    verify(api).revoke("secret");
    assertThat(store.job(exchange)).isEmpty();
    assertThat(store.settings()).isEmpty();
  }

  @Test
  void holdsChangedContentAndRechecksConsentAfterCreatingTheSession() throws IOException {
    stage();
    testing(true);
    when(api.begin(any(), any(), anyInt())).thenAnswer(call -> {
      youtube.disable(BOARD, authorization);
      return SESSION;
    });
    new VideoDelivery(youtube, api, ignored -> {}).deliver(BOARD);
    verify(api, never()).send(any(), any(), any(), anyInt());
    assertThat(store.job(exchange).orElseThrow().session()).contains(SESSION);
    youtube.enable(BOARD, authorization, UploadOptions.defaults());
    store.save(store.job(exchange).orElseThrow().toBuilder().digest("changed").build());
    new VideoDelivery(youtube, api, ignored -> {}).deliver(BOARD);
    assertThat(store.job(exchange).orElseThrow().held()).isTrue();
    verify(api, never()).probe(any(), any(), anyInt());
  }

  @Test
  void deliversSanitizedVideoWithAppAudio() throws IOException {
    final byte[] clip = VideoFixture.withAudio();
    Files.write(root.resolve("demo.webm"), clip);
    capture.stage(root, root, ID, exchange, 1, Optional.of("Chime"));
    final byte[] expected = new WebmRecording().sanitize(clip);
    assertThat(store.mediaContent(exchange)).isEqualTo(expected);
    testing(true);
    doReturn(SUCCESS).when(api).send("token", SESSION, expected, 0);
    new VideoDelivery(youtube, api, ignored -> {}).deliver(BOARD);
    verify(api).send("token", SESSION, expected, 0);
    assertThat(store.link(exchange).video()).isEqualTo("abcdefghijk");
  }

  @Test
  void rejectsTruncatedOversizedAndInconsistentVideo() throws IOException {
    final Path path = root.resolve("demo.webm");
    Files.writeString(path, "not WebM");
    capture.stage(root, root, ID, exchange, 1, Optional.of("Unsafe"));
    assertThat(store.job(exchange)).isEmpty();
    try (final SeekableByteChannel file = Files.newByteChannel(path,
        StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
      file.position(WebmRecording.LIMIT).write(ByteBuffer.wrap(new byte[1]));
    }
    capture.stage(root, root, ID, exchange, 1, Optional.of("Large"));
    assertThat(store.job(exchange)).isEmpty();
    final byte[] clip = VideoFixture.clip();
    clip[clip.length - 60] = 0;
    assertThrows(IOException.class, () -> new WebmRecording().sanitize(clip));
  }
}
