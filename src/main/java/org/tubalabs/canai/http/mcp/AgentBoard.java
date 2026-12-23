package org.tubalabs.canai.http.mcp;

import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import java.io.IOException;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jmx.export.annotation.ManagedOperation;
import org.springframework.jmx.export.annotation.ManagedResource;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.agent.AgentJson;
import org.tubalabs.canai.app.board.data.BoardMcpAccess.Origin;
import org.tubalabs.canai.app.board.registration.BoardLookup;
import org.tubalabs.canai.app.mcp.McpUsage;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.ticket.execution.TestingOperations;

@Component
@ConditionalOnProperty(name = "canai.agent.pid")
@ManagedResource(objectName = AgentBoardMBean.NAME)
@RequiredArgsConstructor
public class AgentBoard implements AgentBoardMBean {
  private final RestartAdmission admission;
  private final BoardLookup boards;
  private final BoardTicketTools tickets;
  private final KnowledgeTools knowledge;
  private final McpUsage usage;
  private final TestingOperations testing;
  private final CodebaseTools codebase;
  private final BoardStatusTools status;

  @ManagedOperation
  @Override
  public String integrate(String request) {
    final Optional<RestartAdmission.Permit> permit = admission.write();
    if (permit.isEmpty()) {
      return "";
    }
    try (final RestartAdmission.Permit ignored = permit.orElseThrow()) {
      final TestingTools.Call call = AgentJson.decode(request, TestingTools.Call.class);
      if (boards.find(call.board().id()).filter(call.board()::equals).isPresent()) {
        return call.execute(testing).orElse("");
      }
    } catch (final IOException unavailable) {
      return "UNAVAILABLE";
    }
    return "NOT_AUTHORIZED";
  }

  @ManagedOperation
  @Override
  public String read(String request) {
    final Optional<RestartAdmission.Permit> permit = admission.read();
    if (permit.isEmpty()) {
      return "";
    }
    try (final RestartAdmission.Permit ignored = permit.orElseThrow()) {
      final Request call = AgentJson.decode(request, Request.class);
      if (boards.find(call.board().id()).filter(call.board()::equals).isPresent()) {
        if (BoardStatusTools.STATUS.name().equals(call.tool())
            || BoardStatusTools.PROBLEMS.name().equals(call.tool())) {
          return AgentJson.encode(status.call(call.board(), call.tool(), call.arguments()));
        }
        if (CodebaseTools.DEFINITION.name().equals(call.tool())) {
          return AgentJson.encode(codebase.call(call.board(), call.arguments()));
        }
        for (final TicketTool tool : TicketTool.values()) {
          if (tool.definition().name().equals(call.tool())) {
            return AgentJson.encode(tickets.call(call.board(), tool, call.arguments()));
          }
        }
        for (final KnowledgeTool tool : KnowledgeTool.values()) {
          if (tool.definition().name().equals(call.tool())) {
            return AgentJson.encode(knowledge.call(call.board(), tool, call.arguments(),
                call.revision().orElse("")));
          }
        }
      }
    } catch (final IOException unavailable) {
      // Do not forward repository details to an agent.
    }
    return AgentJson.encode(CallToolResult.builder().isError(true)
        .addTextContent("UNAVAILABLE").build());
  }

  @ManagedOperation
  @Override
  public boolean report(String observation) {
    final Optional<RestartAdmission.Permit> permit = admission.read();
    if (permit.isEmpty()) {
      return false;
    }
    try (final RestartAdmission.Permit ignored = permit.orElseThrow()) {
      final Observation call = AgentJson.decode(observation, Observation.class);
      usage.record(call.board(), call.tool(), Origin.MANAGED, call.at(), call.success());
      return true;
    }
  }
}
