package org.tubalabs.canai.http.ticket;

import java.net.URI;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import org.tubalabs.canai.app.notification.delivery.DeliveryHistory.Entry;
import org.tubalabs.canai.app.report.BlogReceiptDbo;
import org.tubalabs.canai.app.report.site.BlogFormat;
import org.tubalabs.canai.integration.notification.BlogPost;
import org.tubalabs.canai.integration.notification.Notification;

record PublicationView(Instant at, String channel, String event, String state, int revision,
                       String headline, String body, URI article, String lead, String receipt,
                       String feedback) {
  private static final BlogFormat FORMAT = new BlogFormat();

  static List<PublicationView> rows(List<BlogReceiptDbo> posts, List<Entry> messages) {
    return Stream.concat(posts.stream().map(PublicationView::post),
            messages.stream().map(PublicationView::message))
        .sorted(Comparator.comparing(PublicationView::at).reversed()
            .thenComparing(PublicationView::channel))
        .toList();
  }

  private static PublicationView post(BlogReceiptDbo row) {
    return new PublicationView(row.confirmed(), "Development log", FORMAT.status(row.status()),
        "Published", row.revision(), row.title(), row.body(),
        row.article().filter(PublicationView::web).orElse(null), null, null,
        row.article().isEmpty() ? "Only the original publication date was recorded." : null);
  }

  private static PublicationView message(Entry row) {
    final Notification message = row.message();
    final String body = message.post().map(BlogPost::body).orElse(message.excerpt());
    return new PublicationView(row.at(), row.channel(), FORMAT.label(message.event()), row.state(),
        row.revision(), message.headline(), body,
        message.article().filter(PublicationView::web).orElse(null), row.leadId().orElse(null),
        row.remoteId().orElse(null), row.feedback().orElse(null));
  }

  private static boolean web(URI url) {
    return url.getHost() != null && url.getRawUserInfo() == null
        && ("https".equalsIgnoreCase(url.getScheme()) || "http".equalsIgnoreCase(url.getScheme()));
  }

  public String time() {
    return FORMAT.date(at.atOffset(ZoneOffset.UTC));
  }
}
