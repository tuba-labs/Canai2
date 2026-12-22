package org.tubalabs.canai.http;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URLEncoder;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.codebase.CodebaseMemory;

/** Board-bound reads only. Never forward arbitrary URLs, headers, project names or mutations. */
@RestController
@RequestMapping("/r/{id}/lens")
@RequiredArgsConstructor
class LensController {
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final Set<String> API = Set.of("layout", "repository-map", "tree", "symbol",
      "metrics", "why", "bridges", "scent", "trace", "impact", "impact-analysis", "flows",
      "flow", "repo-info", "adr", "project-health", "blast");
  private static final Set<String> READS = Set.of("list_projects", "index_status", "query_graph",
      "search_graph", "get_architecture", "get_code_snippet", "check_index_coverage",
      "trace_path", "get_graph_schema", "search_code");
  private final BoardBaseService boards;
  private final CodebaseMemory memory;

  @GetMapping("/")
  ResponseEntity<byte[]> page(@PathVariable String id) throws IOException {
    final String html = new String(read(id, "/", new byte[0]), UTF_8)
        .replace("\"/assets/", "\"./assets/")
        .replace("<head>", "<head><script src=\"/lens-bridge.js\"></script>");
    return ResponseEntity.ok().header("Cache-Control", "no-store")
        .header("Content-Security-Policy", "default-src 'self'; style-src 'self' 'unsafe-inline';"
            + " img-src 'self' data: blob:; worker-src 'self' blob:; object-src 'none';"
            + " base-uri 'none'; frame-ancestors 'self'")
        .header("Content-Type", "text/html;charset=UTF-8").body(html.getBytes(UTF_8));
  }

  @GetMapping("/assets/{file}")
  ResponseEntity<byte[]> asset(@PathVariable String id, @PathVariable String file)
      throws IOException {
    require(file.matches("[a-zA-Z0-9_-]+\\.(js|css|woff2|svg)"));
    final String type = switch (file.substring(file.lastIndexOf('.') + 1)) {
      case "js" -> "text/javascript";
      case "css" -> "text/css";
      case "svg" -> "image/svg+xml";
      default -> "font/woff2";
    };
    return ResponseEntity.ok().header("Content-Type", type)
        .header("Cache-Control", "no-store").body(read(id, "/assets/" + file, new byte[0]));
  }

  @GetMapping(value = "/api/{action}", produces = "application/json")
  byte[] api(@PathVariable String id, @PathVariable String action,
      @RequestParam MultiValueMap<String, String> params) throws IOException {
    require(API.contains(action));
    final String key = action.equals("project-health") ? "name" : "project";
    final StringBuilder path = new StringBuilder("/api/").append(action)
        .append('?').append(key).append("=canai");
    params.forEach((name, values) -> {
      require(name.matches("[a-z_]+") && values.size() == 1);
      final String value = values.getFirst();
      if (name.equals(key)) {
        require("canai".equals(value));
      } else {
        require(!name.equals("project") && !name.equals("name") && !value.contains(".."));
        path.append('&').append(name).append('=').append(URLEncoder.encode(value, UTF_8));
      }
    });
    return read(id, path.toString(), new byte[0]);
  }

  @PostMapping(value = "/rpc", consumes = "application/json", produces = "application/json")
  byte[] rpc(@PathVariable String id, @RequestBody JsonNode call) throws IOException {
    final JsonNode params = call.path("params");
    final String tool = params.path("name").asText();
    require(call.path("method").asText().equals("tools/call") && READS.contains(tool)
        && params.path("arguments").isObject() && call.path("id").isIntegralNumber()
        && call.toString().length() <= 65536);
    final ObjectNode args = (ObjectNode) params.get("arguments");
    require(!args.has("project") || args.path("project").asText().equals("canai"));
    if (!tool.equals("list_projects")) {
      args.put("project", "canai");
    }
    final ObjectNode request = JSON.createObjectNode().put("jsonrpc", "2.0")
        .put("id", call.get("id").asLong()).put("method", "tools/call");
    request.putObject("params").put("name", tool).set("arguments", args);
    return read(id, "/rpc", JSON.writeValueAsBytes(request));
  }

  private byte[] read(String id, String route, byte[] body) throws IOException {
    final BoardBaseDbo board = boards.find(id).orElseThrow(
        () -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    try {
      return memory.explore(board, route, body);
    } catch (final IOException | RuntimeException unavailable) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
          "Recheck the testing index in Board settings. Use a release with CBM Lens.");
    }
  }

  private static void require(boolean allowed) {
    if (!allowed) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN);
    }
  }
}
