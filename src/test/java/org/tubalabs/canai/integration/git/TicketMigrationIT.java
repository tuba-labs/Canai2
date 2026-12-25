package org.tubalabs.canai.integration.git;

import static org.assertj.core.api.Assertions.assertThat;
import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.ticket.Maintenance;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;
import org.tubalabs.canai.board.ticket.persistence.files.TicketFiles;
import org.tubalabs.canai.board.ticket.persistence.files.TicketMigration;
import org.tubalabs.canai.board.ticket.persistence.files.TicketYaml;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.tools.ProgressReporter;

@Tag("manual-integration")
class TicketMigrationIT extends TicketRepositoryFixture {
  @Test
  void onlySharedEventsReachTheRemote() throws IOException {
    final Path root = checkout;
    final Path source = Files.createDirectory(root.resolve("source"));
    run(source, "init", "-b", "test").require("Initialize");
    final GitRemote remote = new GitRemote(source.toString(), Optional.empty(), Optional.empty());
    checkout = root.resolve("board");
    new GitBoardCheckout(checkout).create(source, remote, ProgressReporter.NONE);
    open();
    store.allowYoloWhen(() -> true);
    final TicketFiles files = new TicketFiles(checkout);
    final TicketDraft draft = new TicketDraft("Local", "Private", TicketPriority.HIGH, false,
        ENGINE, ENGINE.toBuilder().harness("codex").build());
    final TicketDbo task = store.tickets().createTicket(draft.toBuilder()
        .type(TicketType.YOLO).build());
    final TicketDbo check = store.tickets().saveTicket(store.tickets().createTicket(
        draft.toBuilder().maintenance(Optional.of(new Maintenance(
            Maintenance.Scope.READ_ONLY, ""))).build()).toBuilder().status(TicketStatus.DONE).build());
    final Path local = files.maintenanceArchive().resolve("2026-11").resolve(check.id().value());
    legacy(files.privateTickets().resolve(task.id().value()), task);
    legacy(local, check);
    final TicketMigration migration = new TicketMigration(checkout);
    migration.run("migrate");
    migration.run("verify");
    open();
    assertThat(store.tickets().find(task.id())).contains(task);
    assertThat(store.tickets().find(check.id())).contains(check);
    final TicketDbo shared = create();
    store.prompts().create(shared.id(), PromptType.DESIGN, ENGINE, "Excluded", Optional.empty());
    store.categories().add(shared.id(), "Workflow", "Reviewer");
    store.comments().add(shared.id(), "Reviewer", "Keep feedback");
    store.tickets().saveTicket(shared.toBuilder().status(TicketStatus.DONE).build());
    final BoardHistory history = new GitBoardHistory();
    final String tip = history.checkpoint(checkout, remote.url());
    assertThat(history.synchronize(checkout, remote, tip)).isEmpty();
    assertThat(run(source, "ls-tree", "-r", "canai-board").output())
        .contains(shared.id().value(), "ticket.jsonl")
        .doesNotContain(task.id().value(), check.id().value());
    final GitDreamEvidence evidence = new GitDreamEvidence();
    final List<String> archives = evidence.archives(checkout, "", tip);
    assertThat(archives).hasSize(1);
    assertThat(evidence.categories(checkout, tip, archives.getFirst())).containsExactly("Workflow");
    final Path feedback = Files.createDirectory(root.resolve("feedback"));
    evidence.feedback(checkout, tip, archives, feedback);
    assertThat(Files.readString(feedback.resolve("index.tsv")))
        .contains("comments/", "body.md").doesNotContain("prompts/");
  }

  private void legacy(Path directory, TicketDbo ticket) throws IOException {
    Files.delete(directory.resolve("ticket.jsonl"));
    Files.write(directory.resolve("ticket.yml"), TicketYaml.bytes(ticket.metadata()));
    Files.writeString(directory.resolve("description.md"), ticket.text());
  }
}
