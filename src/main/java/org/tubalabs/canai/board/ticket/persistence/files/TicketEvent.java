package org.tubalabs.canai.board.ticket.persistence.files;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Map;
import org.tubalabs.canai.tools.PortableFilename;

/** A line is a whole transaction. Keys are logical record names relative to the ticket. */
record TicketEvent(int version, long sequence, String ticket, String operation,
                   Map<String, String> writes, List<String> removals,
                   Map<String, String> binaries) {
  static final String NAME = "ticket.jsonl";
  static final String ATTRIBUTES = "ticket.jsonl -text\nattachments/** -text\n"
      + "reportImages/** -text\nsubtaskImages/** -text\nversions/** -text\n";
  private static final ObjectMapper JSON = new ObjectMapper()
      .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
      .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
      .enable(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES);

  static {
    JSON.getFactory().setStreamReadConstraints(StreamReadConstraints.builder()
        .maxStringLength(Integer.MAX_VALUE).build());
  }

  TicketEvent {
    writes = Map.copyOf(writes);
    removals = List.copyOf(removals);
    binaries = Map.copyOf(binaries);
    if (!List.of("create", "update", "delete", "accept", "import").contains(operation)) {
      throw new IllegalArgumentException("Invalid ticket operation");
    }
    writes.keySet().forEach(key -> {
      validate(key);
      if (binary(key)) {
        throw new IllegalArgumentException("Binary content cannot be a text record");
      }
    });
    removals.forEach(TicketEvent::validate);
    binaries.forEach((key, value) -> {
      validate(key);
      validate(value);
      if (!binary(key) || !(value.equals(key) || value.startsWith("versions/"))) {
        throw new IllegalArgumentException("Invalid binary reference");
      }
    });
  }

  static boolean binary(String key) {
    return key.matches("attachments/[^/]+/[^/]+") && !key.endsWith("/metadata.yml")
        || key.matches("(reportImages|subtaskImages)/[^/]+/(image|thumbnail)[.]png");
  }

  private static void validate(String key) {
    for (final String part : key.split("/", -1)) {
      if (!PortableFilename.valid(part)) {
        throw new IllegalArgumentException("Invalid ticket record path");
      }
    }
  }

  static TicketState replay(InputStream input, String id) throws IOException {
    final BufferedReader reader = new BufferedReader(new InputStreamReader(input,
        UTF_8.newDecoder()));
    final TicketState state = new TicketState();
    for (String line = reader.readLine(); line != null; line = reader.readLine()) {
      final TicketEvent event = JSON.readValue(line, TicketEvent.class);
      if (event == null || event.version != 1 || !id.equals(event.ticket)
          || event.sequence != state.sequence() + 1) {
        throw new IOException("Invalid ticket event sequence for " + id);
      }
      state.apply(event);
    }
    if (state.sequence() == 0) {
      throw new IOException("Empty ticket event log");
    }
    return state;
  }

  void stage(Path file) throws IOException {
    try (final OutputStream output = Files.newOutputStream(file, StandardOpenOption.CREATE_NEW)) {
      JSON.writer().without(com.fasterxml.jackson.core.JsonGenerator.Feature.AUTO_CLOSE_TARGET)
          .writeValue(output, this);
      output.write('\n');
    }
  }

  static void publish(Path staged, Path file, long offset) throws IOException {
    try (final FileChannel channel = FileChannel.open(file, StandardOpenOption.WRITE,
        StandardOpenOption.APPEND, LinkOption.NOFOLLOW_LINKS)) {
      if (channel.size() != offset) {
        throw new IOException("Ticket changed during append");
      }
      Files.copy(staged, java.nio.channels.Channels.newOutputStream(channel));
      channel.force(true);
    }
  }
}
