package org.tubalabs.canai.app.agent;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.UnaryOperator;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.integration.ai.HarnessInteraction;
import org.tubalabs.canai.integration.ai.HarnessMedia;
import org.tubalabs.canai.integration.ai.HarnessProgress;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessSteering;
import org.tubalabs.canai.integration.ai.ToolApproval;

/** Bounded, in-memory stream retained until collection. Only unconsumed text crosses JMX. */
@RequiredArgsConstructor
final class CallEvents implements HarnessRequest.ResponseText, HarnessMedia {
  private final int limit;
  private final SteeringChannel steering;
  private final boolean interactive;
  private final Optional<HarnessInteraction.Setup> setup;
  private final UnaryOperator<String> interact;
  private final Set<UUID> decided = new HashSet<>();
  private final Map<UUID, JsonNode> approvals = new LinkedHashMap<>();
  private ToolApproval.Decision decision;
  private final List<String> formats = new ArrayList<>();
  private final List<byte[]> files = new ArrayList<>();
  private final StringBuilder preview = new StringBuilder();
  private int bytes;
  private int base;
  private String key = "";
  private HarnessProgress progress;

  record Update(String key, String text, int next, Optional<HarnessProgress> progress,
                List<String> formats, @JsonInclude(JsonInclude.Include.NON_EMPTY)
                List<JsonNode> approvals) {
  }

  @Override
  public boolean interactiveMcp() {
    return interactive;
  }

  @Override
  public Optional<HarnessInteraction> interaction() {
    return setup.map(options -> new HarnessInteraction(options,
        input -> AgentJson.decode(interact.apply(AgentJson.encode(input)),
            HarnessInteraction.Output.class), this::publish));
  }

  @Override
  public void approvals(List<ToolApproval> pending, ToolApproval.Decision handler) {
    final Map<UUID, JsonNode> prompts = new LinkedHashMap<>();
    pending.forEach(item -> prompts.put(item.id(), AgentJson.tree(item)));
    publish(prompts, handler);
  }

  private synchronized void publish(Map<UUID, JsonNode> pending, ToolApproval.Decision handler) {
    approvals.clear();
    approvals.putAll(pending);
    approvals.keySet().removeAll(decided);
    decision = handler;
  }

  boolean decide(UUID id, boolean allow) {
    final ToolApproval.Decision handler;
    synchronized (this) {
      if (approvals.remove(id) == null) {
        return false;
      }
      decided.add(id);
      handler = decision;
    }
    return handler != null && handler.respond(id, allow);
  }

  synchronized void progress(HarnessProgress value) {
    progress = value;
  }

  @Override
  public synchronized void append(String id, String delta) {
    if (!key.equals(id)) {
      key = id;
      base += preview.length();
      preview.setLength(0);
    }
    preview.append(delta, 0, Math.min(delta.length(), 262144 - preview.length()));
  }

  synchronized Update read(int offset) {
    final int start = Math.clamp(offset - base, 0, preview.length());
    final Update update = new Update(key, preview.substring(start), base + preview.length(),
        Optional.ofNullable(progress), List.copyOf(formats), List.copyOf(approvals.values()));
    progress = null;
    return update;
  }

  @Override
  public void steering(HarnessSteering input) {
    steering.steering(input);
  }

  @Override
  public void reply(String text) {
    steering.assistant(text);
  }

  @Override
  public int maxBytes() {
    return Math.min(limit, 33554432 - bytes);
  }

  @Override
  public synchronized void accept(String mime, InputStream content) {
    if (files.size() >= 10 || maxBytes() < 1) {
      return;
    }
    try {
      final byte[] data = content.readNBytes(maxBytes() + 1);
      if (data.length <= maxBytes()) {
        formats.add(mime);
        files.add(data);
        bytes += data.length;
      }
    } catch (final IOException failure) {
      throw new UncheckedIOException(failure);
    }
  }

  synchronized byte[] media(int index) {
    return files.get(index);
  }
}
