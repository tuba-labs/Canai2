package org.tubalabs.canai.integration.git;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import org.tubalabs.canai.tools.CanaiDirectory;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Independent local history. No board remotes, shared objects or publication refspecs. */
record GitTicketLogs(Path board) {
  private static final String BRANCH = "canai-logs";

  void checkpoint() throws IOException {
    final Path logs = CanaiDirectory.ticketLogs(board);
    if (Files.notExists(logs, NOFOLLOW_LINKS)) {
      return;
    }
    final RepositoryFiles files = new RepositoryFiles(logs);
    final Path local = CanaiDirectory.privateTicketsRoot(board);
    if (!Files.notExists(local, NOFOLLOW_LINKS)
        && new RepositoryFiles(local).entries(local.resolve(".ticket-work")).stream()
            .anyMatch(path -> !path.getFileName().toString().equals(".gitignore"))) {
      throw new IOException("Recover unfinished private ticket writes before archiving logs.");
    }
    final Path git = logs.resolve(".git");
    if (!files.directory(git)) {
      run(logs, "init", "-b", BRANCH).require("Initialize local ticket logs");
    }
    if (!("refs/heads/" + BRANCH).equals(run(logs, "symbolic-ref", "HEAD")
        .require("Read local logs branch"))
        || !run(logs, "remote").require("Inspect log remotes").isEmpty()) {
      throw new GitCheckoutException("Ticket logs require canai-logs with no remotes.");
    }
    final BoardTree tree = new BoardTree(logs, Set.of("tickets_done", "yolo_done"));
    tree.check(false);
    tree.commit("Archive completed maintenance and YOLO tickets");
  }
}
