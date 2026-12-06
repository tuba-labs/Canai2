package org.tubalabs.canai.board.ticket;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.regex.Pattern;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.integration.git.GitRefNames;
import org.tubalabs.canai.tools.MetadataText;

/** The exact source revision and requested destination of a release ticket. */
@Builder(toBuilder = true)
public record ReleaseCandidate(@NonNull String commitId, @NonNull String sourceBranch,
                               @NonNull String targetBranch, @NonNull String tagName) {
  private static final Pattern OBJECT_ID = Pattern.compile("(?:[0-9a-fA-F]{40}|[0-9a-fA-F]{64})");
  private static final DateTimeFormatter TAG_TIME = DateTimeFormatter
      .ofPattern("uuuuMMdd-HHmm", Locale.ROOT).withZone(ZoneOffset.UTC);
  private static final String TITLE_PREFIX = "Release Candidate ";

  public ReleaseCandidate {
    if (!validCommitId(commitId)) {
      throw new IllegalArgumentException("Enter the full commit ID.");
    }
    if (!GitRefNames.validBranch(sourceBranch) || !validTarget(targetBranch, sourceBranch)) {
      throw new IllegalArgumentException("Choose a target branch different from the source.");
    }
    if (!validTag(tagName)) {
      throw new IllegalArgumentException("Enter a valid Git tag name.");
    }
    commitId = commitId.toLowerCase(Locale.ROOT);
  }

  public static boolean validCommitId(String id) {
    return OBJECT_ID.matcher(id).matches();
  }

  public static boolean validTarget(String target, String source) {
    return GitRefNames.validBranch(target) && !target.equals(source);
  }

  public static boolean validTag(String tag) {
    return tag.length() <= TicketFields.TITLE_MAX_LENGTH - TITLE_PREFIX.length()
        && MetadataText.singleLine(tag) && GitRefNames.validTag(tag);
  }

  public static String suggestTag(Instant opened, TicketId id) {
    return TAG_TIME.format(opened) + "-" + id.shortId();
  }

  public String title() {
    return TITLE_PREFIX + tagName;
  }
}
