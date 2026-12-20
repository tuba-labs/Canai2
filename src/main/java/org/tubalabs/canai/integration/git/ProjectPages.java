package org.tubalabs.canai.integration.git;

import static org.tubalabs.canai.integration.git.LocalGitCommand.run;
import static org.tubalabs.canai.integration.git.PagesBranch.Target.INTEGRATED;
import static org.tubalabs.canai.integration.git.PagesBranch.Target.STANDALONE;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Publish a complete static site without checking out a remote branch. */
record ProjectPages(Path directory, GitRemote remote) {
  boolean install(Map<String, String> files) throws IOException {
    if (!files.keySet().equals(Set.of("index.html", "style.css", "canai-site.txt", ".nojekyll"))
        || !files.get("canai-site.txt").strip().equals(PagesBranch.SITE_MARKER)) {
      throw new IOException("Unexpected homepage files.");
    }
    if (!Files.isDirectory(directory.resolve(".git"), LinkOption.NOFOLLOW_LINKS)) {
      throw waiting();
    }
    final Optional<String> parent = pages();
    final boolean installed = parent.filter(this::managed).isPresent();
    if (!installed && parent.isPresent()
        && !parent.equals(GitTicketCli.ref(directory, STANDALONE.ref))) {
      throw new GitCheckoutException("An existing gh-pages site conflicts with setup. "
          + "Review the download or use your existing website build.");
    }
    final String blog = GitPagesBranch.verifiedHead(directory, remote, INTEGRATED)
        .orElseThrow(ProjectPages::waiting);
    return publish(parent, blog, installed ? Map.of() : files);
  }

  boolean update(String revision) throws IOException {
    final Optional<String> parent = pages().filter(this::managed);
    if (parent.isEmpty()) {
      return false;
    }
    if (GitPagesBranch.verifiedHead(directory, remote, INTEGRATED)
        .filter(revision::equals).isEmpty()) {
      throw new GitCheckoutException("The confirmed canai-blog revision changed. Retry delivery.");
    }
    publish(parent, revision, Map.of());
    return true;
  }

  private Optional<String> pages() {
    final Optional<String> head = GitPagesBranch.head(directory, remote, STANDALONE);
    if (head.isPresent() && GitTicketCli.ref(directory, head.orElseThrow()).isEmpty()) {
      remote.run(directory, List.of("fetch", "--no-tags", "--no-recurse-submodules",
          "--no-write-fetch-head", "--", remote.url(), STANDALONE.ref), "Fetch gh-pages");
    }
    return head;
  }

  private boolean managed(String parent) {
    final String path = parent + ":canai-site.txt";
    final LocalGitCommand.Result size = run(directory, "cat-file", "-s", path);
    // Allow a trailing CRLF without loading arbitrary files from an unrelated site.
    return size.ok() && Long.parseLong(size.output()) <= PagesBranch.SITE_MARKER.length() + 2
        && run(directory, "cat-file", "blob", path).require("Read site marker")
            .equals(PagesBranch.SITE_MARKER);
  }

  private boolean migrated(String parent) {
    // Only a confirmed standalone publication owns article and CSS paths at the root.
    return GitTicketCli.ref(directory, STANDALONE.ref)
        .filter(legacy -> run(directory, "merge-base", "--is-ancestor", legacy, parent).ok())
        .isPresent();
  }

  private boolean publish(Optional<String> parent, String blog, Map<String, String> files)
      throws IOException {
    final boolean legacy = parent.filter(this::migrated).isPresent();
    final String tree;
    try (final ProjectIndex index = new ProjectIndex(directory)) {
      index.start(parent);
      for (final Map.Entry<String, String> file : files.entrySet()) {
        index.write(file.getKey(), file.getValue());
      }
      final ProjectNavigation navigation = files.isEmpty()
          ? ProjectNavigation.read(directory, parent.orElseThrow())
          : new ProjectNavigation(List.of());
      if (files.isEmpty()) {
        navigation.update(directory, parent.orElseThrow(), index);
      }
      new ProjectBlog(directory, blog).stage(index, legacy, navigation);
      tree = index.tree();
    }
    if (parent.filter(head -> run(directory, "rev-parse", head + "^{tree}")
        .require("Read current site").equals(tree)).isPresent()) {
      return false;
    }
    final String commit = GitPagesBranch.commit(directory, tree,
        "Publish project website from canai-blog " + blog, parent);
    GitPagesBranch.push(directory, remote, STANDALONE, commit);
    if (!GitPagesBranch.head(directory, remote, STANDALONE).equals(Optional.of(commit))) {
      throw new GitCheckoutException("Cannot confirm website publication to gh-pages.");
    }
    return true;
  }

  private static GitCheckoutException waiting() {
    return new GitCheckoutException("Wait for canai-blog to finish publishing, then retry.");
  }
}
