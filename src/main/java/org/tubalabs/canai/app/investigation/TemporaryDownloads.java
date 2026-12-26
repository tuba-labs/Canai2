package org.tubalabs.canai.app.investigation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.tubalabs.canai.board.ticket.evidence.EvidenceText;
import org.tubalabs.canai.integration.ai.HarnessResult;

/** Only opaque references leave this room. Canai never fetches a provider URL. */
final class TemporaryDownloads {
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final Pattern URL = Pattern.compile("(?i)https?://[^\\s<>\"]+");
  private final LinkedHashMap<UUID, Link> links = new LinkedHashMap<>();

  private record Link(URI uri, Instant expires) {}

  synchronized Optional<URI> find(UUID id) {
    expire();
    return Optional.ofNullable(links.get(id)).map(Link::uri);
  }

  private void expire() {
    final Instant now = Instant.now();
    links.values().removeIf(link -> !link.expires().isAfter(now));
  }

  private synchronized String remember(URI uri) {
    expire();
    if (links.size() >= 100) {
      links.pollFirstEntry();
    }
    final UUID key = UUID.randomUUID();
    links.put(key, new Link(uri, Instant.now().plus(24, ChronoUnit.HOURS)));
    return "provider:" + key;
  }

  /** Operate on decoded JSON strings, including escaped slashes and Unicode escapes. */
  HarnessResult protect(HarnessResult result) throws IOException {
    final JsonNode root = JSON.readTree(result.response());
    final JsonNode safe = clean(root.deepCopy(), false);
    if (safe.equals(root)) {
      return result;
    }
    return new HarnessResult(JSON.writeValueAsString(safe), result.usedEngine(), result.usage(),
        result.threadId(), result.context());
  }

  private JsonNode clean(JsonNode value, boolean answer) {
    if (value instanceof ObjectNode object) {
      object.properties().forEach(entry -> entry.setValue(
          clean(entry.getValue(), "answer".equals(entry.getKey()))));
    } else if (value instanceof ArrayNode array) {
      for (int index = 0; index < array.size(); index++) {
        array.set(index, clean(array.get(index), false));
      }
    } else if (value.isTextual()) {
      final String text = value.textValue();
      final String masked = URL.matcher(text).replaceAll(match -> Matcher.quoteReplacement(
          replace(match.group(), answer, match.start() >= 2 && text.startsWith("](",
              match.start() - 2) || match.start() > 0 && text.charAt(match.start() - 1) == '<')));
      return JSON.getNodeFactory().textNode(EvidenceText.withoutCredentials(masked));
    }
    return value;
  }

  private String replace(String text, boolean answer, boolean markdown) {
    int end = text.length();
    int depth = 0;
    for (int index = 0; index < text.length(); index++) {
      if (text.charAt(index) == '(') {
        depth++;
      } else if (text.charAt(index) == ')' && --depth < 0) {
        end = index;
        break;
      }
    }
    final String suffix = text.substring(end);
    return destination(text.substring(0, end), answer, markdown)
        + URL.matcher(suffix).replaceAll("[link]");
  }

  private String destination(String url, boolean answer, boolean markdown) {
    try {
      final URI uri = new URI(url);
      if (uri.getHost() == null || uri.getRawUserInfo() != null) {
        return "[redacted]";
      }
      if (uri.getRawQuery() == null && uri.getRawFragment() == null
          && EvidenceText.withoutCredentials(url).equals(url)) {
        return answer && !markdown && url.startsWith("https://") ? "<" + url + ">" : url;
      }
      if (answer && "https".equalsIgnoreCase(uri.getScheme()) && url.length() <= 16384) {
        final String reference = remember(uri);
        return markdown ? reference : "[Temporary download](" + reference + ")";
      }
    } catch (final URISyntaxException invalid) {
      // Never include the invalid input in diagnostics.
    }
    return "[redacted]";
  }

  private static final Pattern SIGNED = Pattern.compile(
      "(?i)[?&#](?:sig|signature|x-[a-z]+-signature|sas|access_token|token|api_key|key-pair-id)=");

  static String input(String text, boolean local) {
    final String safe = EvidenceText.withoutCredentials(text);
    if (local && !safe.equals(text) || SIGNED.matcher(text).find()) {
      throw new IllegalArgumentException("Remove credentials and signed links before sending.");
    }
    return safe;
  }

  static String preview(String text) {
    return EvidenceText.withoutCredentials(URL.matcher(text).replaceAll("[link]"));
  }
}
