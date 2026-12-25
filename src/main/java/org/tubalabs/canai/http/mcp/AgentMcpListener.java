package org.tubalabs.canai.http.mcp;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.eclipse.jetty.ee10.servlet.ServletContextHandler;
import org.eclipse.jetty.ee10.servlet.ServletHolder;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.tubalabs.canai.app.agent.RunSubmission;
import org.tubalabs.canai.app.agent.RunSubmission.McpGrant;
import org.tubalabs.canai.app.board.data.BoardMcpAccess;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.integration.ai.McpConnection;
import org.tubalabs.canai.integration.ai.McpEndpoint;

public final class AgentMcpListener extends HttpServlet implements AutoCloseable {
  private final Server server = new Server(new InetSocketAddress("127.0.0.1", 0));
  private final BoardMcpAccess access;
  private final BoardMcpController controller;

  public AgentMcpListener(BoardMcpAccess access, AgentBoardRoute route,
      CanaiRuntimeDirectory runtime) throws Exception {
    this.access = access;
    final BoardToolSet leases = new ResourceLeaseTools();
    final BoardToolSet timings = new TestTimingTools(runtime);
    controller = new BoardMcpController(access, (transport, board) -> {
      final List<BoardTool> local = Stream.of(leases, timings)
          .flatMap(set -> set.tools(board).stream()).toList();
      return BoardTools.server(new AgentMcpTransport(transport, route, local), local, route);
    });
    final ServletContextHandler context = new ServletContextHandler();
    context.addServlet(new ServletHolder(this), "/*");
    server.setHandler(context);
    server.start();
    access.listening(((ServerConnector) server.getConnectors()[0]).getLocalPort());
  }

  public McpConnection connect(RunSubmission submission) {
    final McpGrant grant = submission.mcp().orElseThrow();
    final BoardBaseDbo board = access.registered(submission.board(), grant.registration());
    return (grant.leases()
        ? access.connectWorkspace(board, grant.revision(), submission.id(),
            Path.of(submission.workspace()), submission.timeout(), grant.testing())
        : access.connect(board, grant.revision())).orElseThrow();
  }

  @Override
  protected void doPost(HttpServletRequest request, HttpServletResponse response)
      throws ServletException, IOException {
    final String path = request.getRequestURI();
    if (!McpEndpoint.isBoardPath(path)) {
      response.setStatus(404);
      return;
    }
    controller.serve(path.substring(McpEndpoint.BOARD_PATH.length()), request, response);
  }

  @Override
  public void close() throws Exception {
    server.stop();
    controller.close();
  }
}
