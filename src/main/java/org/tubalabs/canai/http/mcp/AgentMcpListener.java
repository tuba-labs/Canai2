package org.tubalabs.canai.http.mcp;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.stream.Stream;
import org.eclipse.jetty.ee10.servlet.ServletContextHandler;
import org.eclipse.jetty.ee10.servlet.ServletHolder;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.tubalabs.canai.app.agent.RunSubmission;
import org.tubalabs.canai.app.board.data.BoardMcpAccess;
import org.tubalabs.canai.integration.ai.HarnessRequest.Access;
import org.tubalabs.canai.integration.ai.McpConnection;
import org.tubalabs.canai.integration.ai.McpEndpoint;

public final class AgentMcpListener extends HttpServlet implements AutoCloseable {
  private final Server server = new Server(new InetSocketAddress("127.0.0.1", 0));
  private final BoardMcpAccess access;
  private final BoardMcpController controller;

  public AgentMcpListener(BoardMcpAccess access, AgentBoardRoute route) throws Exception {
    this.access = access;
    final ResourceLeaseTools leases = new ResourceLeaseTools();
    controller = new BoardMcpController(access, (transport, board) -> BoardTools.server(transport,
        Stream.concat(route.tools(board).stream(), leases.tools(board).stream()).toList(), route));
    final ServletContextHandler context = new ServletContextHandler();
    context.addServlet(new ServletHolder(this), "/*");
    server.setHandler(context);
    server.start();
    access.listening(((ServerConnector) server.getConnectors()[0]).getLocalPort());
  }

  public McpConnection connect(RunSubmission submission) {
    final boolean write = submission.access() == Access.WORKSPACE_WRITE
        && submission.request().type().usesResourceLeases();
    return (write ? access.connectWrite(submission.board(), submission.request().contextRevision(),
        submission.id(), submission.timeout(), submission.request().type().integratesTesting())
        : access.connect(submission.board(), submission.request().contextRevision())).orElseThrow();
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
