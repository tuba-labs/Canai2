package org.tubalabs.canai.http.investigation;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.web.util.UriUtils;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.board.investigation.Conversation;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentReferences;
import org.tubalabs.canai.integration.github.GitHubRepository;

record ChatLinks(BoardBaseDbo board, Conversation chat, Optional<String> commit) {
  private static final Pattern FILE = Pattern.compile("repo:([^#?]+)(#L[0-9]+(?:-L[0-9]+)?)?");

  String labelFiles(String text) {
    String labeled = text;
    for (final UUID id : TicketAttachmentReferences.in(text)) {
      final String name = chat.files().filter(file -> file.id().equals(id)).findFirst()
          .map(file -> file.name().replace("\\", "\\\\").replace("[", "\\[").replace("]", "\\]"))
          .orElse("Attachment");
      labeled = labeled.replace("${attachment:" + id + "}", "[" + name + "](attachment:" + id + ")");
    }
    return labeled;
  }

  Optional<String> resolve(String destination, boolean image) {
    if (destination.startsWith("attachment:")) {
      return chat.files().filter(file -> destination.equals("attachment:" + file.id()))
          .findFirst().map(file -> "/r/" + board.id() + "/investigations/" + chat.header().id()
              + "/files/" + file.id() + (image ? "?inline=true" : ""));
    }
    if (image) {
      return Optional.empty();
    }
    if (destination.matches("provider:[0-9a-f-]{36}")) {
      return Optional.of("/r/" + board.id() + "/investigations/" + chat.header().id()
          + "/provider/" + destination.substring("provider:".length()));
    }
    final Matcher match = FILE.matcher(destination);
    if (match.matches() && commit.isPresent() && !match.group(1).contains("..")
        && !match.group(1).startsWith("/") && !match.group(1).contains("\\")) {
      final String path = UriUtils.encodePath(match.group(1), StandardCharsets.UTF_8);
      final String lines = Optional.ofNullable(match.group(2)).orElse("");
      return GitHubRepository.fromCloneUrl(board.gitPath())
          .map(repo -> "https://github.com/" + repo.owner() + "/" + repo.name()
              + "/blob/" + commit.get() + "/" + path + lines);
    }
    return Optional.of(destination).filter(url -> url.startsWith("https://")
        || url.startsWith("http://") || url.startsWith("#"));
  }
}
