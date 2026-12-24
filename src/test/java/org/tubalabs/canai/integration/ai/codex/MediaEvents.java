package org.tubalabs.canai.integration.ai.codex;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.integration.ai.HarnessRequest;

/** Feed app-server events to the real turn listener for an offline investigation. */
public final class MediaEvents {
  private MediaEvents() {
  }

  public static void produce(HarnessRequest request, Path home, byte[] png, byte[] webm)
      throws IOException {
    final UUID thread = UUID.randomUUID();
    final JsonMapper json = new JsonMapper();
    final Path prompt = Files.writeString(home.resolve("prompt.md"), "Generate media");
    final CodexMedia media = new CodexMedia(home, request.media().orElseThrow(), prompt);
    final CodexServerTurn turn = new CodexServerTurn(thread, "current", request, json.reader(),
        new CodexTurnUsage(false), Optional.of(media));
    final Path directory = Files.createDirectories(home.resolve("generated_images")
        .resolve(thread.toString()));
    final Path saved = Files.write(directory.resolve("generated.png"), png);
    final ObjectNode event = json.createObjectNode().put("method", "item/completed");
    final ObjectNode params = event.putObject("params").put("threadId", thread.toString())
        .put("turnId", "previous");
    final ObjectNode image = params.putObject("item").put("type", "imageGeneration")
        .put("id", "foreign").put("status", "completed").put("savedPath", saved.toString());
    turn.accept(event);
    params.put("turnId", "current");
    image.put("id", "failed").put("status", "failed");
    turn.accept(event);
    image.put("id", "outside").put("status", "completed")
        .put("savedPath", Files.write(home.resolve("unrelated.png"), png).toString());
    turn.accept(event);
    image.put("id", "native").put("savedPath", saved.toString());
    turn.accept(event);
    turn.accept(event);
    Files.writeString(saved, "changed after verification");
    final ObjectNode tool = params.putObject("item").put("type", "mcpToolCall")
        .put("server", "fixture").put("tool", "render").put("status", "completed")
        .put("id", "tool");
    final ArrayNode blocks = tool.putObject("result").putArray("content");
    blocks.addObject().put("type", "image").put("mimeType", "image/png")
        .put("data", Base64.getEncoder().encodeToString(png));
    blocks.addObject().put("type", "resource").putObject("resource")
        .put("mimeType", "video/webm").put("uri", "fixture://clip")
        .put("blob", Base64.getEncoder().encodeToString(webm));
    turn.accept(event);
  }
}
