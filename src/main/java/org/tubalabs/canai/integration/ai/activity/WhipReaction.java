package org.tubalabs.canai.integration.ai.activity;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonFormat;
import java.util.List;
import java.util.UUID;

/** One progress report, identified independently of its percentage and wording. */
public record WhipReaction(UUID run, long sequence,
                           @JsonAlias("text")
                           @JsonFormat(with = JsonFormat.Feature.ACCEPT_SINGLE_VALUE_AS_ARRAY)
                           List<String> lines) {
  public WhipReaction {
    lines = List.copyOf(lines);
  }
}
