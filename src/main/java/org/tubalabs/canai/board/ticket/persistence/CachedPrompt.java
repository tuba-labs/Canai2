package org.tubalabs.canai.board.ticket.persistence;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;

/** Keep large archived messages lossless in memory. Listing exchanges needs only the header. */
final class CachedPrompt {
  private static final int LARGE = 64 * 1024;
  private final TicketChild header;
  private final byte[] compressed;

  private CachedPrompt(TicketChild header, String text) throws IOException {
    this.header = header;
    final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (final DeflaterOutputStream stream = new DeflaterOutputStream(bytes)) {
      stream.write(text.getBytes(UTF_8));
    }
    compressed = bytes.toByteArray();
  }

  static Object archive(Object record) throws IOException {
    if (record instanceof TicketPromptRequestDbo request && request.message().length() >= LARGE) {
      return new CachedPrompt(request.toBuilder().message("").build(), request.message());
    }
    if (record instanceof TicketPromptResponseDbo reply && reply.message().length() >= LARGE) {
      return new CachedPrompt(reply.toBuilder().message("").build(), reply.message());
    }
    return record;
  }

  static Object read(Object stored, Class<?> type) throws IOException {
    final Object data = stored instanceof CachedPrompt prompt ? prompt.header : stored;
    if (data instanceof TicketPromptRequestDbo request
        && type == TicketPromptExchange.Request.class) {
      return new TicketPromptExchange.Request(request.ticketId(), request.id(), request.type(),
          request.requestedEngine(), request.timestamp(), request.contextRevision(),
          request.correctionOf());
    }
    if (data instanceof TicketPromptResponseDbo response
        && type == TicketPromptExchange.Response.class) {
      return new TicketPromptExchange.Response(response.ticketId(), response.id(),
          response.successfullyCalled(), response.timestamp(), response.usedEngine(),
          response.tokenUse(), response.sessionId(), response.timing(), response.pricing(),
          response.paused());
    }
    if (stored instanceof CachedPrompt prompt) {
      return prompt.restore();
    }
    return data;
  }

  private TicketChild restore() throws IOException {
    try (final InflaterInputStream stream = new InflaterInputStream(
        new ByteArrayInputStream(compressed))) {
      final String message = new String(stream.readAllBytes(), UTF_8);
      if (header instanceof TicketPromptRequestDbo request) {
        return request.toBuilder().message(message).build();
      }
      return ((TicketPromptResponseDbo) header).toBuilder().message(message).build();
    }
  }
}
