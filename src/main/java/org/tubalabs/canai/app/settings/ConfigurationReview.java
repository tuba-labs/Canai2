package org.tubalabs.canai.app.settings;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import org.tubalabs.canai.board.configuration.ConfigurationReceiptDbo;

public record ConfigurationReview(String revision, boolean disclosure, List<Change> changes,
                                  String problem) {
  private static final ObjectMapper JSON = new ObjectMapper();

  public record Change(String file, String accepted, String incoming) {
  }

  static ConfigurationReview compare(ConfigurationReceiptDbo saved, Map<String, String> incoming,
      boolean disclosure, String problem) throws IOException {
    final Map<String, String> current = saved.accepted();
    final TreeSet<String> names = new TreeSet<>(current.keySet());
    names.addAll(incoming.keySet());
    final List<Change> changes = names.stream()
        .filter(name -> !java.util.Objects.equals(current.get(name), incoming.get(name)))
        .map(name -> new Change(name, current.get(name), incoming.get(name))).toList();
    try {
      final byte[] bytes = JSON.writeValueAsBytes(List.of(new TreeMap<>(current),
          new TreeMap<>(incoming), disclosure));
      final String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
          .digest(bytes));
      return new ConfigurationReview(hash, disclosure, changes, problem);
    } catch (final NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
