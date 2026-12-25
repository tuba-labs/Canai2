package org.tubalabs.canai.board.ticket;

import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.deser.DeserializationProblemHandler;

/** Only repository readers accept retired values. New requests use the current enum. */
public final class StoredTicketTypes extends DeserializationProblemHandler {
  public static final String RETIRED = "MICRO_IMPLEMENTATION";

  @Override
  public Object handleWeirdStringValue(DeserializationContext context, Class<?> type,
      String value, String message) {
    return type == TicketType.class && RETIRED.equals(value)
        ? TicketType.IMPLEMENTATION : NOT_HANDLED;
  }
}
