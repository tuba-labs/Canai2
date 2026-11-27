package org.tubalabs.canai.board.ticket;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

public class TicketIdGenerator {
  private static final String BASE32 = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
  private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyMMdd", Locale.ROOT)
      .withZone(ZoneOffset.UTC);

  public String generate(Instant date) {
    final StringBuilder id = new StringBuilder("CA-").append(DATE.format(date)).append('-');
    final ThreadLocalRandom random = ThreadLocalRandom.current();
    for (int i = 0; i < 6; i++) {
      id.append(BASE32.charAt(random.nextInt(BASE32.length())));
    }
    return id.toString();
  }

  public static String shortId(String id) {
    return id.substring(id.lastIndexOf('-') + 1);
  }
}
