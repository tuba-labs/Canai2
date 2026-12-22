package org.tubalabs.canai.integration.git;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.spy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.board.skills.SkillCatalog;
import org.tubalabs.canai.board.skills.SkillDbo;
import org.tubalabs.canai.integration.git.GitSkills.Change;
import org.tubalabs.canai.integration.git.GitSkills.Publication;
import org.tubalabs.canai.integration.git.GitSkills.Snapshot;
import org.tubalabs.canai.integration.git.GitSkills.Target;

@Tag("manual-integration")
class GitSkillsIT {
  private static final String SKILL = ".agents/skills/ui-design/SKILL.md";
  private final GitSkills skills = new GitSkillsCli();
  private final SkillDbo draft = new SkillDbo("layout", "When editing views", "# Review\n");
  @TempDir
  Path root;
  private Path checkout;
  private Path server;
  private GitRemote remote;
  private Target target;

  @BeforeEach
  void initialize() throws IOException {
    checkout = Files.createDirectory(root.resolve("source"));
    server = Files.createDirectory(root.resolve("remote.git"));
    git(server, "init", "--bare");
    git(checkout, "init", "-b", "test");
    git(checkout, "config", "user.name", "Tester");
    git(checkout, "config", "user.email", "tester@example.invalid");
    git(checkout, "config", "core.autocrlf", "false");
    Files.writeString(checkout.resolve("AGENTS.md"), "Keep this");
    Files.createDirectories(checkout.resolve(".codex/skills/personal"));
    Files.writeString(checkout.resolve(".codex/skills/personal/SKILL.md"), "Other");
    git(checkout, "add", ".");
    advance();
    git(checkout, "push", server.toString(), "test:refs/heads/deploy",
        "test:refs/heads/canai-board");
    remote = new GitRemote(server.toString(), Optional.empty(), Optional.empty());
    target = new Target(checkout, remote, "test");
  }

  @Test
  void publishesOnlyReviewedDocumentsAndRejectsAStaleRevision() throws IOException {
    Files.writeString(checkout.resolve("Shop.md"), "Rule");
    Files.writeString(checkout.resolve("AGENTS.md"), "See [Shop](Shop.md)");
    git(checkout, "add", "Shop.md", "AGENTS.md");
    advance();
    final GitDocuments documents = new GitDocumentsCli();
    final GitDocuments.Tree tree = documents.tree(target);
    final Path view = root.resolve("pinned");
    documents.prepare(target, tree.revision(), view);
    Files.writeString(checkout.resolve("Shop.md"), "Dirty");
    assertThat(git(view, "show", "HEAD:Shop.md")).isEqualTo("Rule");
    assertThat(git(view, "rev-parse", "HEAD")).isEqualTo(tree.revision());
    final GitDocuments.Snapshot before = documents.read(target, tree,
        Set.of("Shop.md"), Set.of("Shop.md"));
    assertThat(before.files()).containsEntry("Shop.md", "Rule").containsKey("AGENTS.md");
    final String commit = documents.publish(target, before,
        Map.of("AGENTS.md", "Updated", "Shop.md", ""), () -> remote);
    assertThat(git(server, "rev-parse", "test")).isEqualTo(commit);
    assertThat(git(server, "show", "deploy:AGENTS.md")).isEqualTo("Keep this");
    assertThat(documents.read(target, documents.tree(target), Set.of("AGENTS.md"), Set.of())
        .files()).containsExactlyEntriesOf(
        Map.of("AGENTS.md", "Updated"));
    assertThatThrownBy(() -> documents.publish(target, before, Map.of("AGENTS.md", "Stale"),
        () -> remote)).isInstanceOf(GitOperationException.class);
  }

  @Test
  void createsThenReopensTheSingleReviewedFile() {
    final Snapshot empty = skills.read(target);
    assertThat(empty.documents()).isEmpty();
    final Change change = new SkillCatalog(empty).review(Optional.empty(), draft);
    assertThat(git(server, "rev-parse", "test")).isEqualTo(empty.revision());
    final Publication saved = skills.publish(target, change, () -> remote);
    assertThat(saved.refreshed()).isTrue();
    assertThat(git(checkout, "rev-parse", "HEAD")).isEqualTo(saved.commit());
    assertThat(git(server, "diff", "--name-only", empty.revision(), "test"))
        .isEqualTo(change.path());
    assertThat(git(server, "rev-parse", "deploy")).isEqualTo(empty.revision());
    assertThat(git(server, "rev-parse", "canai-board")).isEqualTo(empty.revision());
    assertThat(new SkillCatalog(skills.read(target)).find("layout").skill()).isEqualTo(draft);
    assertThatThrownBy(() -> skills.publish(target, change, () -> remote))
        .isInstanceOf(GitOperationException.class);
  }

  @Test
  void preservesSupportingFilesMetadataAndDirtyIndex() throws IOException {
    final Path folder = Files.createDirectories(checkout.resolve(SKILL).getParent());
    Files.writeString(folder.resolve("reference.md"), "Details");
    Files.writeString(checkout.resolve(SKILL), """
        ---
        name: settings-ui
        metadata: {author: team}
        description: old
        ---
        Read [this](reference.md).
        """);
    git(checkout, "add", ".agents");
    advance();
    Files.writeString(checkout.resolve("AGENTS.md"), "Staged");
    git(checkout, "add", "AGENTS.md");
    Files.writeString(checkout.resolve("AGENTS.md"), "Unstaged");
    final SkillCatalog catalog = new SkillCatalog(skills.read(target));
    final SkillDbo renamed = catalog.find("ui-design").skill().toBuilder().name("layout").build();
    final Change change = catalog.review(Optional.of("ui-design"), renamed);
    assertThat(skills.publish(target, change, () -> remote).refreshed()).isFalse();
    assertThat(git(server, "diff", "--name-only", change.revision(), "test")).isEqualTo(SKILL);
    assertThat(git(server, "show", "test:" + SKILL)).contains("metadata: {author: team}",
        "[this](reference.md)");
    assertThat(git(checkout, "show", ":AGENTS.md")).isEqualTo("Staged");
    assertThat(Files.readString(checkout.resolve("AGENTS.md"))).isEqualTo("Unstaged");
    assertThat(new SkillCatalog(skills.read(target)).find("ui-design").skill()).isEqualTo(renamed);
  }

  @Test
  void refusesLinkedDirectoriesAndFiles() {
    final String blob = git(checkout, "rev-parse", "HEAD:AGENTS.md");
    git(checkout, "update-index", "--add", "--cacheinfo", "120000", blob, SKILL);
    git(checkout, "update-index", "--add", "--cacheinfo", "120000", blob, ".agents/skills/link");
    advance();
    final Snapshot snapshot = skills.read(target);
    assertThat(snapshot.documents()).isEmpty();
    assertThat(snapshot.unreadable()).containsExactlyInAnyOrder("ui-design", "link");
    final Change unsafe = new Change(snapshot.revision(), "link", "", "new");
    assertThatThrownBy(() -> skills.publish(target, unsafe, () -> remote))
        .isInstanceOf(SkillTree.UnsafePath.class);
    assertThat(git(server, "rev-parse", "test")).isEqualTo(snapshot.revision());
  }

  @Test
  void racingRemoteAdvanceCannotBeOverwritten() {
    final Change change = new SkillCatalog(skills.read(target)).review(Optional.empty(), draft);
    final GitRemote writer = spy(remote);
    doAnswer(call -> {
      Files.writeString(checkout.resolve("AGENTS.md"), "Concurrent work");
      git(checkout, "add", "AGENTS.md");
      advance();
      return call.callRealMethod();
    }).when(writer).run(any(), anyList(), eq("Publish verified changes"));
    assertThatThrownBy(() -> skills.publish(target, change, () -> writer))
        .isInstanceOf(GitOperationException.class);
    assertThat(git(server, "show", "test:AGENTS.md")).isEqualTo("Concurrent work");
    assertThat(skills.read(target).documents()).isEmpty();
  }

  private void advance() {
    git(checkout, "commit", "-m", "Fixture");
    git(checkout, "push", server.toString(), "test");
  }

  private static String git(Path working, String... args) {
    return LocalGitCommand.run(working, args).require("Fixture");
  }
}
