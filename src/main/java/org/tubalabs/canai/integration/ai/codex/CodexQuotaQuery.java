package org.tubalabs.canai.integration.ai.codex;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.EOFException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.quota.HarnessQuota;

/** Reads account metadata through the Codex app-server stdio protocol. */
@RequiredArgsConstructor
final class CodexQuotaQuery {
  private final ObjectMapper json;

  List<HarnessQuota> read(ProcessBuilder command) {
    try {
      final Process child = command.redirectError(ProcessBuilder.Redirect.DISCARD).start();
      try {
        final FutureTask<JsonNode> query = new FutureTask<>(() -> exchange(child));
        Thread.startVirtualThread(query);
        return CodexRateLimits.remaining(query.get(12, TimeUnit.SECONDS));
      } finally {
        child.destroyForcibly();
      }
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new AgentException("The Codex quota check was interrupted.", e);
    } catch (final ExecutionException e) {
      throw new AgentException("Could not read Codex quota.", e.getCause());
    } catch (final IOException | TimeoutException e) {
      throw new AgentException("Could not read Codex quota.", e);
    }
  }

  private JsonNode exchange(Process child) throws IOException {
    try (final BufferedReader in = child.inputReader(StandardCharsets.UTF_8);
         final BufferedWriter out = child.outputWriter(StandardCharsets.UTF_8)) {
      out.write("""
          {"id":1,"method":"initialize","params":{"clientInfo":{"name":"canai","version":"1"}}}
          """);
      out.flush();
      response(in, 1);
      out.write("""
          {"method":"initialized","params":{}}
          {"id":2,"method":"account/rateLimits/read","params":{}}
          """);
      out.flush();
      return response(in, 2);
    }
  }

  private JsonNode response(BufferedReader in, int id) throws IOException {
    for (String line = in.readLine(); line != null; line = in.readLine()) {
      final JsonNode message = json.readTree(line);
      if (message != null && message.path("id").asInt(-1) == id) {
        if (!message.path("result").isObject()) {
          throw new IOException("Codex could not supply account quota.");
        }
        return message.get("result");
      }
    }
    throw new EOFException("Codex closed the quota query.");
  }
}
