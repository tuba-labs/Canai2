package org.tubalabs.canai.board.memories;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.Optional;
import org.tubalabs.canai.board.CardColor;

/** The saved knowledge version pins every entry and alias approved for removal. */
record CategoryRemovalDbo(String category,
                          @JsonInclude(JsonInclude.Include.ALWAYS) @JsonProperty(required = true)
                          Optional<String> destination,
                          String version, String instructionRevision, Optional<CardColor> color) {
}
