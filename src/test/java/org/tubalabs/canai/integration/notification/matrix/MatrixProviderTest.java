package org.tubalabs.canai.integration.notification.matrix;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.Mockito.mock;

import java.net.URI;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.integration.notification.BlogPost;
import org.tubalabs.canai.integration.notification.DeliveryFeedback;
import org.tubalabs.canai.integration.notification.Notification;
import org.tubalabs.canai.integration.notification.Notification.Event;
import org.tubalabs.canai.integration.notification.NotificationProvider.Access;
import org.tubalabs.canai.integration.notification.NotificationProvider.Result;
import org.tubalabs.canai.integration.notification.NotificationProvider.Status;
import org.tubalabs.canai.integration.notification.matrix.MatrixClient.Response;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixSessions;

class MatrixProviderTest {
  private static final Access ACCESS = MatrixAddress.input("https://chat.example:8448/",
      "@bot:example", "BOT", "!news:example");
  private static final Notification POST = new Notification(Event.APPROVAL, "New page", "Approved",
      "Public excerpt", Optional.of(URI.create("https://example/post")),
      Optional.of(URI.create("https://example/image.png")));

  @Test
  void firstSubscribedUpdateKeepsLinksAfterShorteningTheReportAtACodePointBoundary() {
    final String text = "🚀".repeat(5999);
    final BlogPost post = new BlogPost("team", text + "🚀more", Optional.empty(),
        "CA-261219-ABC234-1-", 0, "digest");
    final Notification first = POST.toBuilder().post(Optional.of(post))
        .excerpt("🚀".repeat(239) + "…").screenshot(Optional.empty())
        .testUrl(Optional.of(URI.create("https://test.example.org"))).build();
    final MatrixProvider provider = new MatrixProvider(request -> {
      assertThat(request.body()).isEqualTo("New page · Approved\n\n" + text
          + "…\n\nhttps://example/post\nOpen test: https://test.example.org");
      return new Response("PLAIN", "$first", 0);
    }, mock(MatrixSessions.class));
    assertThat(provider.send(ACCESS, UUID.randomUUID(), first, Optional.empty()).messageId())
        .contains("$first");
  }

  @Test
  void keepsPrivateRouteAndSuppliesOnlyPublicFieldsForAnUpdate() {
    final UUID transaction = UUID.randomUUID();
    final MatrixProvider provider = new MatrixProvider(request -> {
      assertThat(request.destination().homeserver()).isEqualTo("https://chat.example:8448");
      assertThat(request.transaction()).isEqualTo(transaction);
      assertThat(request.parent()).contains("$original");
      assertThat(request.body()).contains("New page", "Approved", "Public excerpt",
          "https://example/post", "https://example/image.png",
          "Open test: https://test.example.org");
      assertThat(request.toString() + request.destination() + ACCESS).doesNotContain("example");
      return new Response("ENCRYPTED", "$reply", 0);
    }, mock(MatrixSessions.class));
    final Result sent = provider.send(ACCESS, transaction, POST.toBuilder()
        .testUrl(Optional.of(URI.create("https://test.example.org"))).build(),
        Optional.of("$original"));
    assertThat(sent.messageId()).contains("$reply");
    assertThat(sent.feedback()).contains(DeliveryFeedback.ENCRYPTED);
    assertThat(provider.replies() && provider.idempotent()).isTrue();
  }

  @Test
  void refusesUnboundAccessAndUnsafeServerUrls() {
    for (final String url : new String[]{"http://example", "https://secret@example",
        "https://example?key=value", "https://example/../redirect", "https://example#secret"}) {
      assertThatIllegalArgumentException()
          .isThrownBy(() -> MatrixAddress.input(url, "@sender:test", "ID", "!room"))
          .withMessageNotContaining("secret");
    }
    assertThatIllegalArgumentException().isThrownBy(() -> MatrixAddress.parse(new Access("", "")));
    assertThatIllegalArgumentException().isThrownBy(() ->
        MatrixAddress.input("https://example", "@bot:example", "../test", "!room"));
  }

  @Test
  void mapsOnlyConfirmedMissingParentsToReplacement() {
    assertThat(result("PARENT").status()).isEqualTo(Status.UNAVAILABLE);
    assertThat(result("TRUST").status()).isEqualTo(Status.UNAVAILABLE);
    assertThat(result("MISSING_PARENT").status()).isEqualTo(Status.MISSING_PARENT);
    assertThat(result("LIMIT").status()).isEqualTo(Status.RETRY);
    assertThat(result("LIMIT").retryAt()).isEqualTo(123456L);
    assertThat(result("NETWORK").status()).isEqualTo(Status.RETRY);
    assertThat(result("PLAIN").status()).isEqualTo(Status.UNKNOWN);
  }

  private static Result result(String code) {
    final MatrixProvider provider = new MatrixProvider(input -> new Response(code, null, 123456L),
        mock(MatrixSessions.class));
    return provider.send(ACCESS, UUID.randomUUID(), POST, Optional.of("$parent"));
  }
}
