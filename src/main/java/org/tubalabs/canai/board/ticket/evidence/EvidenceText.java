package org.tubalabs.canai.board.ticket.evidence;

import java.util.regex.Pattern;

/** Filter entire fields before matching or dividing evidence into pages. */
public final class EvidenceText {
  private static final Pattern PRIVATE_KEY = Pattern.compile(
      "(?is)-----BEGIN [^-]*PRIVATE KEY-----.*?(?:-----END [^-]*PRIVATE KEY-----|\\z)");
  private static final Pattern CREDENTIAL = Pattern.compile(
      "(?i)(?:(?:authorization|cookie|password|passwd|pwd|secret|token|api[ _-]?key"
          + "|access[ _-]?key(?:[ _-]?id)?|private[ _-]?key|signature|credential)"
          + "[\"']?\\h*[:=]\\s*[^\\r\\n]*"
          + "|--(?:api-key|password|access-token|token|secret)\\h+[^\\r\\n]*"
          + "|\\bbearer\\s+\\S+|\\bbasic\\s+(?=\\S*(?-i:[A-Z0-9+/=]))\\S+"
          + "|\\b[a-z][\\w+.-]{0,32}://[^\\s/@]+@"
          + "|\\b(?:github_pat_|gh[pousr]_|sk-|xox[baprs]-|AIza)[\\w.-]{6,}"
          + "|(?:AKIA|ASIA)[A-Z0-9]{16}"
          + "|\\beyJ[\\w-]+\\.[\\w-]+\\.[\\w-]+"
          + ")");
  private static final Pattern ATTACHMENT = Pattern.compile(
      "(?i)(?:\\$\\{attachment:[\\da-f-]{36}}"
          + "|(?<!\\S)(?:\\S*?[/\\\\])?attachments[/\\\\]\\S+)");

  private EvidenceText() {
  }

  public static String safe(String value) {
    return ATTACHMENT.matcher(withoutCredentials(value)).replaceAll("[redacted]");
  }

  public static String withoutCredentials(String value) {
    final String text = PRIVATE_KEY.matcher(value).replaceAll("[redacted]");
    return CREDENTIAL.matcher(text).replaceAll("[redacted]");
  }
}
