package org.tubalabs.canai.integration.ai.codex;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.tubalabs.canai.board.ticket.evidence.EvidenceText;
import org.tubalabs.canai.integration.ai.ToolApproval;
import org.tubalabs.canai.integration.ai.ToolApproval.Command;

/**
 * Only the command approval RPC carries the exact shell invocation. Never rebuild it from
 * parsed command actions, proposed prefix rules, history or browser input.
 */
final class CodexCommandApproval {
  static final String METHOD = "item/commandExecution/requestApproval";
  static final Map<String, String> DECLINE = Map.of("decision", "decline");
  private static final Pattern PRIVATE = Pattern.compile(
      "(?i)[\\p{Cf}\\p{Cs}\\p{Zl}\\p{Zp}]|[\\p{Cc}&&[^\\n\\t]]"
          + "|[\\w.+-]@[\\w.-]+\\.[\\w-]+|://[^\\s]*[?#@]"
          + "|[/\\\\](?:users|home|attachments|\\.ssh|\\.aws|\\.gnupg)[/\\\\]"
          + "|(?:^|[\\s/\\\\])\\.env\\b"
          + "|(?:password|passwd|token|secret|credential|authorization|cookie|signature"
          + "|api[-_ ]?key|access[-_ ]?key|private[-_ ]?key|client[-_ ]?secret)\\b"
          + "|(?:^|\\s)(?:-u|--user|--auth|--pass|--?encodedcommand)[\\s=:]"
          + "|\\b(?:sig|pwd|pat|sessionid)\\s*=");

  private CodexCommandApproval() {
  }

  static CodexConfirmation parse(JsonNode id, JsonNode params) {
    final String item = params.path("itemId").textValue();
    final String line = params.path("command").textValue();
    final String cwd = params.path("cwd").textValue();
    final String purpose = params.path("reason").textValue();
    if (item == null || item.isBlank() || cwd == null || !absolute(cwd)
        || params.has("kind") && !"command".equals(params.path("kind").textValue())
        || params.hasNonNull("networkApprovalContext")
        || params.hasNonNull("arguments") || params.hasNonNull("args") || params.hasNonNull("argv")
        || params.hasNonNull("availableDecisions")
            && !offersOnce(params.get("availableDecisions"))) {
      return null;
    }
    final String directory = directory(cwd);
    // A redacted command could conceal what the user would actually authorize.
    if (!visible(line, 32768) || !visible(directory, 4096) || !visible(purpose, 2000)
        || directory.contains("\n") || directory.contains("\t")) {
      return null;
    }
    final ToolApproval prompt = new ToolApproval(UUID.randomUUID(), "Shell command", purpose, "",
        new Command(line, directory));
    return new CodexConfirmation(id, item, prompt, Map.of("decision", "accept"), DECLINE);
  }

  private static boolean absolute(String cwd) {
    return cwd.startsWith("/") || cwd.startsWith("\\\\") || cwd.matches("[a-zA-Z]:[/\\\\].*");
  }

  private static boolean offersOnce(JsonNode choices) {
    if (choices.isArray()) {
      for (final JsonNode choice : choices) {
        if ("accept".equals(choice.textValue())) {
          return true;
        }
      }
    }
    return false;
  }

  // Board checkouts usually live under the server account. Use its exact home-relative path.
  private static String directory(String cwd) {
    final String home = System.getProperty("user.home");
    if (cwd.equals(home) || cwd.startsWith(home + "\\") || cwd.startsWith(home + "/")) {
      return "~" + cwd.substring(home.length());
    }
    return cwd;
  }

  private static boolean visible(String text, int limit) {
    if (text == null || text.isBlank() || text.length() > limit) {
      return false;
    }
    final String plain = text.replace("\"", "").replace("'", "").replace("`", "");
    return !PRIVATE.matcher(plain).find() && EvidenceText.safe(plain).equals(plain)
        && (plain.equals(text) || EvidenceText.safe(text).equals(text));
  }
}
