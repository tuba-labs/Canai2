package org.tubalabs.canai.http.ticket;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import org.springframework.web.util.UriUtils;
import org.tubalabs.canai.integration.git.GitRefNames;
import org.tubalabs.canai.integration.git.MergeRefs;
import org.tubalabs.canai.integration.github.GitHubRepository;

/** Build web links from the registered source repository, never from the checkout or a reply. */
record TicketGitLinks(Optional<String> repository) {
  static TicketGitLinks from(String gitPath) {
    try {
      return new TicketGitLinks(Optional.ofNullable(gitPath).flatMap(GitHubRepository::fromCloneUrl)
          .map(repo -> "https://github.com/" + repo.owner() + "/" + repo.name()));
    } catch (final IllegalArgumentException invalid) {
      return new TicketGitLinks(Optional.empty());
    }
  }

  public Reference branch(String name) {
    final Optional<String> url = repository.filter(root -> GitRefNames.validBranch(name))
        .map(root -> root + "/tree/" + UriUtils.encodePath(name, StandardCharsets.UTF_8));
    return new Reference(name, "Branch " + name, url.orElse(null));
  }

  public Reference commit(String revision) {
    return commit(revision, false);
  }

  public Reference shortCommit(String revision) {
    return commit(revision, true);
  }

  Optional<Reference> compare(String label, String base, String head) {
    if (!MergeRefs.validCommit(base) || !MergeRefs.validCommit(head)) {
      return Optional.empty();
    }
    return repository.map(root -> new Reference(label, label + " from " + base + " to " + head,
        root + "/compare/" + base + ".." + head));
  }

  private Reference commit(String revision, boolean abbreviate) {
    if (!MergeRefs.validCommit(revision)) {
      return new Reference(revision, revision, null);
    }
    final String text = abbreviate ? revision.substring(0, 12) : revision;
    return new Reference(text, "Commit " + revision,
        repository.map(root -> root + "/commit/" + revision).orElse(null));
  }

  record Reference(String text, String description, String url) {
  }
}
