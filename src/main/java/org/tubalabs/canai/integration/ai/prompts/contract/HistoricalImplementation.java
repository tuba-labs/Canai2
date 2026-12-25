package org.tubalabs.canai.integration.ai.prompts.contract;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;

/** Read-only compatibility for saved exchanges. Never compile an unrecognized saved schema. */
final class HistoricalImplementation {
  private static final String PREFIX = "micro-implementation-v";
  // SHA-256 of the complete bundled schemas, including the question and telemetry variants.
  private static final Map<String, Integer> VERSIONS = Map.of(
      "7d004104b6493b7beb000a6bf51e32fff5e1b15b3d40d14417e459c09ca71cad", 1,
      "29a7b37664b1e7e34941bca4a2d7491e91bdd44f1ba88c1469ae6a4b1a97c35f", 2,
      "c3ae79fc9d8e735dd791520f9603bdf7195392032bfdd3dc1b16eb5d606ced25", 2,
      "584c659598845b8ffb6d6f4109bf9dff2ef343e3a151dc4b6c3e9600fbe4fd77", 2,
      "0bd49c4e3ba9e6be313604ba643885231825f1da654d026daba1aa589e047c53", 2,
      "95a3a19009935cef280f3541c7bcc93462d25d5a337298e0c768060360eb36ca", 3,
      "bc234a765e943f985e73b52db0ef1972c7713133807986f191f1ba9cfbb2fa5c", 4);

  private HistoricalImplementation() {
  }

  static Optional<ResponseContract> restore(String prompt) {
    final String heading = "## Final reply (";
    final int first = prompt.indexOf(heading);
    final String legacy = "Return one JSON object matching ";
    final int offset = first < 0 ? prompt.lastIndexOf(legacy + PREFIX) : first;
    final String marker = first < 0 ? legacy : heading;
    if (offset < 0 || !prompt.startsWith(marker + PREFIX, offset)) {
      return Optional.empty();
    }
    final int start = prompt.indexOf('\n', offset) + 1;
    final int end = prompt.indexOf('\n', start);
    if (first < 0 && end >= 0) {
      return Optional.empty();
    }
    final String schema = prompt.substring(start, end < 0 ? prompt.length() : end);
    try {
      final byte[] digest = MessageDigest.getInstance("SHA-256")
          .digest(schema.getBytes(StandardCharsets.UTF_8));
      final Integer version = VERSIONS.get(HexFormat.of().formatHex(digest));
      if (version == null || !prompt.startsWith(marker + PREFIX + version
          + (first < 0 ? ".\n" : ")\n"), offset)) {
        return Optional.empty();
      }
      return Optional.of(new ResponseContract(ReplyKind.IMPLEMENTATION, PREFIX + version,
          ResponseContract.JSON.readTree(schema)));
    } catch (final NoSuchAlgorithmException | JsonProcessingException impossible) {
      throw new IllegalStateException("Cannot restore a trusted historical schema.", impossible);
    }
  }

  static void normalize(String version, ObjectNode reply) {
    if (!version.startsWith(PREFIX)) {
      return;
    }
    switch (reply.path("outcome").asText()) {
      case "cosmetic" -> {
        reply.put("outcome", "implemented");
        reply.put("summary", reply.path("summary").asText() + "\n\nBrowser verification\n"
            + reply.remove("browserVerification").asText());
        reply.remove("reviewedFiles");
        if (reply.has("images")) {
          reply.set("ticketImages", reply.remove("images"));
        }
      }
      case "escalate" -> {
        reply.put("outcome", "failed");
        reply.put("progress", "Resume this work as an Implementation.");
      }
      default -> { }
    }
  }
}
