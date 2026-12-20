package org.tubalabs.canai.app.report.site;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.integration.github.GitHubRepository;

@Tag("manual-integration")
class HomepageBuildIT {
  @Test
  void buildsProjectAndBlogSeparatelyWithoutPublishingCheckoutFiles(@TempDir Path root)
      throws Exception {
    final Map<String, String> sources = Homepage.sources(new GitHubRepository("team", "Summit"));
    for (final Map.Entry<String, String> source : sources.entrySet()) {
      final Path path = root.resolve(source.getKey());
      Files.createDirectories(path.getParent());
      Files.writeString(path, source.getValue());
    }
    final Path blog = Files.createDirectory(root.resolve("blog"));
    for (final Map.Entry<String, byte[]> file : new BlogRenderer().empty().entrySet()) {
      Files.write(blog.resolve(file.getKey()), file.getValue());
    }
    Files.writeString(blog.resolve("private.txt"), "Private");
    build(root, "first");
    assertThat(root.resolve("first/devblog/index.html")).content()
        .contains("No updates yet", "../index.html");
    final Path home = root.resolve("website/index.html");
    final String custom = Files.readString(home).replace("Project overview", "About Summit");
    Files.writeString(home, custom);
    Files.writeString(root.resolve("website/trail-guide.html"), custom);
    Files.writeString(blog.resolve("CA-261220-BP3FP4.html"), "<nav></nav><p>New post</p>");
    build(root, "second");
    assertThat(home).content().isEqualTo(custom);
    assertThat(root.resolve("second/index.html")).content()
        .contains("About Summit", "Trail guide", "devblog/");
    assertThat(root.resolve("second/devblog/CA-261220-BP3FP4.html")).content()
        .contains("../trail-guide.html", "New post");
    assertThat(root.resolve("second/devblog/private.txt")).doesNotExist();
    assertThat(root.resolve("second/build.mjs")).doesNotExist();
  }

  private static void build(Path root, String output) throws IOException, InterruptedException {
    final Process process = new ProcessBuilder("node", "website/build.mjs", "blog", output)
        .directory(root.toFile()).redirectErrorStream(true).start();
    try {
      assertThat(process.waitFor(15, TimeUnit.SECONDS)).isTrue();
      assertThat(process.exitValue()).as("%s", process.inputReader().readLine()).isZero();
    } finally {
      process.destroyForcibly();
    }
  }
}
