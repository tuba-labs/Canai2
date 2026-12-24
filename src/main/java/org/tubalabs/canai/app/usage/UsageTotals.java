package org.tubalabs.canai.app.usage;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.integration.ai.TokenCost;
import org.tubalabs.canai.integration.ai.TokenUsage;

/** Additive measurements plus exact set unions. Coverage travels with each subtotal. */
public final class UsageTotals {
  public long attempts;
  public long failed;
  public long interrupted;
  public long missingTokens;
  public long samples;
  public long completionOnly;
  public long input;
  public long cached;
  public long output;
  public long knownCache;
  public long priced;
  public BigDecimal usd = BigDecimal.ZERO;
  public long elapsed;
  public long timed;
  public long resource;
  public long resourceReports;
  public long merge;
  public long merges;
  public long toolFailures;
  public long sessionReports;
  public Set<UUID> sessions = new HashSet<>();
  public Map<String, Long> worker = new HashMap<>();
  public Map<String, Long> tools = new HashMap<>();
  public Map<String, Long> internal = new HashMap<>();
  public Map<String, Long> skills = new HashMap<>();

  void tokens(TokenUsage tokens, TokenCost rates, boolean incremental) {
    samples++;
    if (!incremental) {
      completionOnly++;
    }
    input += tokens.inputTokens();
    output += tokens.outputTokens();
    if (tokens.cachedInputTokens().isPresent()) {
      cached += tokens.cachedInputTokens().getAsLong();
      knownCache++;
    }
    if (rates != null) {
      usd = usd.add(rates.estimate(tokens));
      priced++;
    }
  }

  void complete(UsageDbo item) {
    if (item.kind() == UsageDbo.Kind.ATTEMPT) {
      attempts++;
      if (item.failed()) {
        failed++;
      }
      if (item.interrupted()) {
        interrupted++;
      }
      if (item.usage().samples().isEmpty()) {
        missingTokens++;
      }
      if (item.session() != null) {
        sessions.add(item.session());
        sessionReports++;
      }
      if (item.elapsed() != null) {
        elapsed += item.elapsed();
        timed++;
      }
      if (item.resource() != null) {
        resource += item.resource();
        resourceReports++;
      }
    }
    toolFailures += item.usage().toolFailures();
    add(tools, item.usage().tools());
    add(internal, item.usage().internal());
    add(skills, item.usage().skills());
  }

  public void include(UsageTotals other) {
    attempts += other.attempts;
    failed += other.failed;
    interrupted += other.interrupted;
    missingTokens += other.missingTokens;
    samples += other.samples;
    completionOnly += other.completionOnly;
    input += other.input;
    cached += other.cached;
    output += other.output;
    knownCache += other.knownCache;
    priced += other.priced;
    usd = usd.add(other.usd);
    elapsed += other.elapsed;
    timed += other.timed;
    resource += other.resource;
    resourceReports += other.resourceReports;
    merge += other.merge;
    merges += other.merges;
    toolFailures += other.toolFailures;
    sessionReports += other.sessionReports;
    sessions.addAll(other.sessions);
    add(worker, other.worker);
    add(tools, other.tools);
    add(internal, other.internal);
    add(skills, other.skills);
  }

  private static void add(Map<String, Long> target, Map<String, Long> source) {
    source.forEach((key, count) -> target.merge(key, count, Long::sum));
  }
}
