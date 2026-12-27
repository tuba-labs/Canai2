package org.tubalabs.canai.http.mcp;

import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.json.schema.JsonSchemaValidator;
import io.modelcontextprotocol.json.schema.JsonSchemaValidator.ValidationResponse;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.ListToolsResult;
import java.io.IOException;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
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
import org.tubalabs.canai.integration.ai.HarnessInteraction;
import org.tubalabs.canai.integration.ai.codex.CodexInteraction;

@Component
@ConditionalOnProperty(name = "canai.agent.pid")
@ManagedResource(objectName = AgentBoardMBean.NAME)
@RequiredArgsConstructor
public class AgentBoard implements AgentBoardMBean {
  private final RestartAdmission admission;
  private final BoardLookup boards;
  private final BoardTools catalog;
  private final McpUsage usage;
  private final TestingOperations testing;
  private final JsonSchemaValidator validator = loadValidator();

  private static JsonSchemaValidator loadValidator() {
    // Load the provider before standby readiness. A JMX thread may lack the app class loader.
    final JsonSchemaValidator validator = McpJsonDefaults.getSchemaValidator();
    final ValidationResponse check = validator.validate(Map.of("type", "object"), Map.of());
    if (!check.valid()) {
      throw new IllegalStateException("MCP input validation failed at startup: "
          + check.errorMessage());
    }
    return validator;
  }

  @ManagedOperation
  @Override
  public String tools(String request) {
    final Optional<RestartAdmission.Permit> permit = admission.read();
    if (permit.isEmpty()) {
      return "";
    }
    try (final RestartAdmission.Permit ignored = permit.orElseThrow()) {
      final Discovery scope = AgentJson.decode(request, Discovery.class);
      if (boards.find(scope.board().id()).filter(scope.board()::equals).isPresent()) {
        final boolean legacy = scope.implementation() && testing.legacyRun(scope.board());
        return AgentJson.encode(new ListToolsResult(catalog.tools(scope.board())
            .filter(tool -> tool.access() == BoardTool.Access.AUTHENTICATED
                || legacy && tool.access() == BoardTool.Access.IMPLEMENTATION)
            .map(BoardTool::definition).toList(), null));
      }
      return "NOT_AUTHORIZED";
    } catch (final IOException unavailable) {
      return "UNAVAILABLE";
    }
  }

  @ManagedOperation
  @Override
  public String interact(String request) {
    final Optional<RestartAdmission.Permit> permit = admission.read();
    if (permit.isEmpty()) {
      return "";
    }
    try (final RestartAdmission.Permit ignored = permit.orElseThrow()) {
      return AgentJson.encode(CodexInteraction.respond(
          AgentJson.decode(request, HarnessInteraction.Input.class)));
    }
  }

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
    return dispatch(AgentJson.decode(request, Request.class), Optional.empty());
  }

  @ManagedOperation
  @Override
  public String execute(String request) {
    final Execution call = AgentJson.decode(request, Execution.class);
    return dispatch(call.request(), Optional.of(call.exchange()));
  }

  private String dispatch(Request call, Optional<UUID> exchange) {
    final Optional<RestartAdmission.Permit> permit = exchange.isPresent()
        ? admission.write() : admission.read();
    if (permit.isEmpty()) {
      return "";
    }
    try (final RestartAdmission.Permit ignored = permit.orElseThrow()) {
      if (boards.find(call.board().id()).filter(call.board()::equals).isEmpty()) {
        return "NOT_AUTHORIZED";
      }
      final Optional<BoardTool> found = catalog.tools(call.board())
          .filter(tool -> tool.definition().name().equals(call.tool())).findFirst();
      if (found.isEmpty()) {
        return "NOT_AUTHORIZED";
      }
      final BoardTool tool = found.orElseThrow();
      if (tool.access() == BoardTool.Access.IMPLEMENTATION && exchange.isEmpty()) {
        return IMPLEMENTATION;
      }
      final BoardTool.Access expected = exchange.isPresent()
          ? BoardTool.Access.IMPLEMENTATION : BoardTool.Access.AUTHENTICATED;
      return tool.access() == expected
          ? new ManagedToolContext(call, exchange).invoke(tool, validator) : "NOT_AUTHORIZED";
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
