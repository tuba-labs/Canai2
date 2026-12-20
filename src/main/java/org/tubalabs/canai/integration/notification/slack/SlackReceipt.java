package org.tubalabs.canai.integration.notification.slack;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Provider-owned delivery ID. Slack timestamps are strings, including trailing zeroes. */
record SlackReceipt(String channel, String timestamp) {
  private static final Pattern RECEIPT = Pattern.compile("([CG][A-Z0-9]+):([0-9]+\\.[0-9]+)");

  static Optional<SlackReceipt> parse(String id) {
    final Matcher match = RECEIPT.matcher(id);
    return match.matches() ? Optional.of(new SlackReceipt(match.group(1), match.group(2)))
        : Optional.empty();
  }

  String id() {
    return channel + ":" + timestamp;
  }
}
