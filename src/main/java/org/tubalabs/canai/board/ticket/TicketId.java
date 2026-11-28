package org.tubalabs.canai.board.ticket;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Objects;
import java.util.random.RandomGenerator;
import java.util.regex.Pattern;

/**
 * A ticket identifier in the canonical CA-yyMMdd-XXXXXX format.
 */
public record TicketId(@JsonValue String value) {
  private static final String BASE32 = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
  private static final int SUFFIX_LENGTH = 6;
  private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyMMdd", Locale.ROOT)
      .withZone(ZoneOffset.UTC);
  private static final Pattern FORMAT =
      Pattern.compile("CA-[0-9]{6}-[" + BASE32 + "]{" + SUFFIX_LENGTH + "}");

  @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
  public TicketId {
    Objects.requireNonNull(value, "value");
    if (!FORMAT.matcher(value).matches()) {
      throw new IllegalArgumentException("Invalid ticket ID: " + value
          + ". Expected CA-yyMMdd-XXXXXX (for example, CA-260101-ABC234). "
          + "Use the CA prefix, a date with two digits each for year, month, and day, "
          + "and a six-character suffix using only " + BASE32 + ". Separate them with hyphens.");
    }
  }

  public static TicketId generate(Instant date, RandomGenerator random) {
    final StringBuilder id = new StringBuilder("CA-").append(DATE.format(date)).append('-');
    for (int i = 0; i < SUFFIX_LENGTH; i++) {
      id.append(BASE32.charAt(random.nextInt(BASE32.length())));
    }
    return new TicketId(id.toString());
  }

  public String shortId() {
    return value.substring(value.length() - SUFFIX_LENGTH);
  }

  @Override
  public String toString() {
    return value;
  }
}
