package org.tubalabs.canai.integration.ai.codex.trust;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tomlj.Toml;
import org.tubalabs.canai.integration.ai.codex.trust.CodexTrust.State;

class CodexTrustTest {
  @TempDir
  Path home;

  @Test
  void restoresPriorDecisionsAndPreservesOtherBoardsAcrossRestart() throws IOException {
    final Path source = home.resolve("Source repo");
    final Path workspace = home.resolve("workspace");
    final Path other = home.resolve("other");
    final Path manual = home.resolve("manual");
    final Path config = home.resolve("config.toml");
    final String options = "sandbox_mode = 'read-only'\r\napproval_policy = 'never'\r\n";
    final String initial = options + "[projects.'" + source + "']\r\n"
        + "trust_level = 'untrusted' # user\r\n[projects.'" + manual + "']\r\n"
        + "trust_level = 'trusted'\r\n";
    Files.writeString(config, initial);
    final CodexTrust trust = new CodexTrust(home.toString(), "");
    trust.change(other, Set.of(other), true);
    trust.change(source, Set.of(source, manual), true);
    final CodexTrust reopened = new CodexTrust(home.toString(), "");
    reopened.inherit(source, workspace);
    final String granted = Files.readString(config);
    assertThat(granted).startsWith(options);
    for (final Path path : List.of(source, workspace, manual, other)) {
      assertThat(Toml.parse(granted).getString(List.of("projects", path.toString(), "trust_level")))
          .isEqualTo("trusted");
    }
    reopened.inherit(source, workspace);
    assertThat(Files.readString(config)).isEqualTo(granted);
    reopened.change(source, Set.of(), false);
    final String revoked = Files.readString(config);
    assertThat(revoked).startsWith(initial).doesNotContain("workspace");
    assertThat(reopened.state(source)).isEqualTo(State.DISABLED);
    assertThat(reopened.state(other)).isEqualTo(State.ENABLED);
    reopened.inherit(source, workspace);
    reopened.inherit(source, home.resolve("new"));
    assertThat(Files.readString(config)).isEqualTo(revoked);
  }

  @Test
  void keepsAnExternalRevocationInsideItsProject() throws IOException {
    final Path config = home.resolve("config.toml");
    final Path source = home.resolve("source");
    final CodexTrust trust = new CodexTrust(home.toString(), "");
    trust.change(source, Set.of(source), true);
    Files.writeString(config, Files.readString(config).replace("\"trusted\"", "\"untrusted\""));
    assertThat(trust.state(source)).isEqualTo(State.INCOMPLETE);
    trust.change(source, Set.of(), false);
    assertThat(Toml.parse(Files.readString(config))
        .getString(List.of("projects", source.toString(), "trust_level"))).isEqualTo("untrusted");
  }

  @Test
  void independentTrustDoesNotEnableInheritance() throws IOException {
    final Path config = home.resolve("config.toml");
    final Path source = home.resolve("source");
    final String user = "[projects.'" + source + "']\ntrust_level = 'trusted' # personal\n";
    Files.writeString(config, user);
    final CodexTrust trust = new CodexTrust(home.toString(), "");
    assertThat(trust.state(source)).isEqualTo(State.INDEPENDENT);
    trust.inherit(source, home.resolve("workspace"));
    assertThat(Files.readString(config)).isEqualTo(user);
    trust.change(source, Set.of(source), true);
    assertThat(trust.state(source)).isEqualTo(State.ENABLED);
    trust.change(source, Set.of(), false);
    assertThat(Files.readString(config)).isEqualTo(user);
  }

  @Test
  void preservesExistingProjectOptionsAndRejectsMalformedFiles() throws IOException {
    final Path config = home.resolve("config.toml");
    final Path source = home.resolve("source");
    final String initial = "[projects.'" + source + "']\nother = 'kept'\n";
    Files.writeString(config, initial);
    final CodexTrust trust = new CodexTrust(home.toString(), "");
    trust.change(source, Set.of(source), true);
    trust.change(source, Set.of(), false);
    assertThat(Files.readString(config)).isEqualTo(initial);
    Files.writeString(config, "secret = 'fixture");
    assertThatThrownBy(() -> trust.change(source, Set.of(source), true))
        .isInstanceOf(IOException.class).hasMessageNotContaining("fixture");
    assertThat(Files.readString(config)).isEqualTo("secret = 'fixture");
  }
}
