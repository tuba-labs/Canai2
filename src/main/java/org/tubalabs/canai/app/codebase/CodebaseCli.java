package org.tubalabs.canai.app.codebase;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Component;

@Component
class CodebaseCli {
  private static final ObjectMapper JSON = new ObjectMapper();

  void index(CodebaseProject project) throws IOException {
    final JsonNode result = run(project, 900, "cli", "--quiet", "--json", "index_repository",
        "--repo-path", project.snapshot().toString(), "--name", "canai");
    if (!"indexed".equals(result.path("status").asText())
        || !"canai".equals(result.path("project").asText()) || !project.indexed()) {
      throw new IOException("Index was not confirmed.");
    }
  }

  JsonNode query(CodebaseProject project, GraphQuery query) throws IOException {
    if (query.mode().equals("symbols")) {
      return run(project, 30, "cli", "--quiet", "--json", "search_graph", "--project", "canai",
          "--format", "json", "--limit", "30", "--name-pattern",
          query.symbol().replace(".", "\\.").replace("$", "\\$"));
    }
    return graph(project, query.statement());
  }

  JsonNode graph(CodebaseProject project, String statement) throws IOException {
    return run(project, 30, "cli", "--quiet", "--json", "query_graph", "--project", "canai",
        "--format", "json", "--query", statement);
  }

  private JsonNode run(CodebaseProject project, int seconds, String... args) throws IOException {
    final Path output = Files.createTempFile(project.root(), "result-", ".json");
    try {
      final Process process = project.command(args).redirectOutput(output.toFile()).start();
      try {
        process.getOutputStream().close();
        if (!process.waitFor(seconds, TimeUnit.SECONDS) || process.exitValue() != 0
            || Files.size(output) > 262144) {
          throw new IOException("Codebase Memory command failed.");
        }
      } catch (final InterruptedException interrupted) {
        Thread.currentThread().interrupt();
        throw new IOException("Codebase Memory interrupted.", interrupted);
      } finally {
        if (process.isAlive()) {
          process.destroyForcibly();
        }
      }
      try (final InputStream input = Files.newInputStream(output)) {
        final JsonNode result = JSON.readTree(input);
        if (result == null || result.path("isError").asBoolean(true)
            || !result.path("structuredContent").isObject()) {
          throw new IOException("Unexpected Codebase Memory response.");
        }
        return result.get("structuredContent");
      }
    } finally {
      Files.deleteIfExists(output);
    }
  }
}
