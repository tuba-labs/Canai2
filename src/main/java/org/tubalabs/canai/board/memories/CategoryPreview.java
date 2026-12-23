package org.tubalabs.canai.board.memories;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import org.tubalabs.canai.board.categories.CategoryChange;
import org.tubalabs.canai.board.categories.CategoryEvidence;
import org.tubalabs.canai.board.categories.CategoryReview;

public record CategoryPreview(CategoryEvidence selected, String color, CategoryEvidence other,
                              String otherColor, boolean conflict, boolean ambiguous,
                              List<String> destinations, String expected) {
  private static final ObjectMapper JSON = new ObjectMapper();

  static CategoryPreview from(CategoryDiscussion context, String name, CategoryChange change,
      CategoryContents contents) throws IOException {
    context.validate(name, change);
    final CategoryEvidence selected = context.scan().require(name);
    final CategoryReview merge = change.other() == null ? null
        : context.scan().propose(name, change.other(), change.reason());
    final String otherColor = merge == null ? "" : context.color(change.other());
    final List<String> destinations = contents == null ? List.of()
        : context.scan().categories().stream().map(CategoryEvidence::name)
            .filter(item -> !item.equals(name)).toList();
    final String expected = UUID.nameUUIDFromBytes(JSON.writeValueAsBytes(List.of(
        change, selected, context.color(name), context.knowledge(), destinations,
        contents == null ? "" : contents.revision(), otherColor,
        merge == null ? "" : merge.proposal().revision()))).toString();
    return new CategoryPreview(selected, context.color(name), merge == null ? null : merge.other(),
        otherColor, merge != null && merge.conflict(), contents != null && contents.ambiguous(),
        destinations, expected);
  }
}
