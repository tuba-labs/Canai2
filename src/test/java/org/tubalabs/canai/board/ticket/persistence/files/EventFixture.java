package org.tubalabs.canai.board.ticket.persistence.files;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/** Simulate external changes to logical records, including deliberately invalid test data. */
public record EventFixture(Path root, String key) {
  public static EventFixture at(Path record) {
    Path root = record;
    while (!Files.isRegularFile(root.resolve(TicketEvent.NAME))) {
      root = root.getParent();
      if (root == null) {
        throw new IllegalArgumentException("No ticket for " + record);
      }
    }
    return new EventFixture(root, root.relativize(record).toString().replace('\\', '/'));
  }

  public Path log() {
    return root.resolve(TicketEvent.NAME);
  }

  private TicketState state() throws IOException {
    try (final InputStream input = Files.newInputStream(log())) {
      return TicketEvent.replay(input, root.getFileName().toString());
    }
  }

  public String read() throws IOException {
    return state().text().get(key);
  }

  public boolean exists() throws IOException {
    return state().keys().anyMatch(name -> name.equals(key) || name.startsWith(key + "/"));
  }

  public void write(byte[] bytes) throws IOException {
    write(new String(bytes, StandardCharsets.UTF_8));
  }

  public void write(String value) throws IOException {
    append(Map.of(key, value), List.of());
  }

  public void remove() throws IOException {
    append(Map.of(), List.of(key));
  }

  private void append(Map<String, String> writes, List<String> removals) throws IOException {
    final TicketEvent event = new TicketEvent(1, state().sequence() + 1, root.getFileName().toString(), "update",
        writes, removals, Map.of());
    final Path temp = Files.createTempFile(root, "fixture", ".tmp");
    Files.delete(temp);
    event.stage(temp);
    TicketEvent.publish(temp, log(), Files.size(log()));
    Files.delete(temp);
  }
}
