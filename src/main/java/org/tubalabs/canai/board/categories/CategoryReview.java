package org.tubalabs.canai.board.categories;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.tubalabs.canai.board.InvalidSetting;
import org.tubalabs.canai.board.memories.CategoryInstructionsDbo;

public record CategoryReview(CategoryProposalDbo proposal, CategoryEvidence recommended,
                             CategoryEvidence other) {
  private static final ObjectMapper JSON = new ObjectMapper();

  static CategoryReview propose(CategoryEvidence first, CategoryEvidence second, String reason)
      throws IOException {
    final List<CategoryEvidence> pair = ordered(first, second);
    final String material = digest(pair.stream().map(CategoryEvidence::material).toList());
    final CategoryProposalDbo proposal = new CategoryProposalDbo(UUID.randomUUID(), first.name(),
        second.name(), reason, material, digest(pair), false);
    return new CategoryReview(proposal, first, second);
  }

  static boolean current(CategoryProposalDbo item, CategoryEvidence first, CategoryEvidence second)
      throws IOException {
    final List<CategoryEvidence> pair = ordered(first, second);
    return digest(pair).equals(item.revision())
        && digest(pair.stream().map(CategoryEvidence::material).toList()).equals(item.evidence());
  }

  private static List<CategoryEvidence> ordered(CategoryEvidence first, CategoryEvidence second) {
    return first.name().compareTo(second.name()) < 0
        ? List.of(first, second) : List.of(second, first);
  }

  public boolean conflict() {
    return !recommended.instructions().isBlank() && !other.instructions().isBlank()
        && !recommended.instructions().equals(other.instructions());
  }

  public String result(String resolution) {
    if (conflict()) {
      if (resolution.isBlank()) {
        throw new InvalidSetting("resolution",
            "Resolve the different instructions before approval.");
      }
      return resolution;
    }
    return recommended.instructions().isBlank() ? other.instructions() : recommended.instructions();
  }

  public CategoryInstructionsDbo survivor(String name) {
    if (recommended.name().equals(name)) {
      return recommended.document();
    }
    if (other.name().equals(name)) {
      return other.document();
    }
    throw new InvalidSetting("survivor", "Choose one of the reviewed categories.");
  }

  private static String digest(Object value) throws IOException {
    try {
      final byte[] bytes = JSON.writeValueAsBytes(value);
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    } catch (final NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
