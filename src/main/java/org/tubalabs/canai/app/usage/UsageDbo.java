package org.tubalabs.canai.app.usage;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.UUID;
import lombok.Builder;
import org.tubalabs.canai.integration.ai.RunUsage;
import org.tubalabs.canai.integration.ai.TokenCost;

/** One execution, independent MCP invocation or closed queue interval. Times are UTC epoch ms. */
@Builder(toBuilder = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public record UsageDbo(UUID id, long start, long end, Kind kind, Dimensions dimensions,
                       String ticket, UUID session, boolean failed, Long elapsed, Long resource,
                       TokenCost rates, RunUsage usage, boolean incremental,
                       @JsonInclude(JsonInclude.Include.NON_DEFAULT) boolean interrupted) {
  public enum Kind {
    ATTEMPT, MCP, WORKER, MERGE
  }
}
