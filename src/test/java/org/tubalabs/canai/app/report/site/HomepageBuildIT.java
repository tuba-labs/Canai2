package org.tubalabs.canai.app.report.site;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.report.DreamPostDbo;
import org.tubalabs.canai.app.report.ReportSnapshot;
import org.tubalabs.canai.app.report.ReportSnapshot.Article;
import org.tubalabs.canai.app.report.ReportSnapshot.Iteration;
import org.tubalabs.canai.app.report.ReportSnapshot.Status;
import org.tubalabs.canai.board.knowledge.DreamFinding.Action;
import org.tubalabs.canai.board.knowledge.DreamFinding.Kind;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.report.Excitement;
import org.tubalabs.canai.integration.github.GitHubRepository;

@Tag("manual-integration")
class HomepageBuildIT {
  private final BlogRenderer renderer = new BlogRenderer();
  private final List<Article> catalog = new ArrayList<>();

  @Test
  void buildsProjectAndBlogSeparatelyWithoutPublishingCheckoutFiles(@TempDir Path root)
      throws Exception {
    final Map<String, String> sources =
        Homepage.sources(new GitHubRepository("team", "Summit"), "");
    for (final Map.Entry<String, String> source : sources.entrySet()) {
      final Path path = root.resolve(source.getKey());
      Files.createDirectories(path.getParent());
      Files.writeString(path, source.getValue());
    }
    final Path blog = Files.createDirectory(root.resolve("blog"));
    write(blog, renderer.empty());
    Files.writeString(blog.resolve("private.txt"), "Private");
    build(root, "first");
    assertThat(root.resolve("first/index.html")).content().contains("No updates yet", "devblog/");
    final Path home = root.resolve("website/index.html");
    final String custom = Files.readString(home).replace("Project overview", "About Summit");
    Files.writeString(home, custom);
    Files.writeString(root.resolve("website/trail-guide.html"), custom);
    Files.writeString(root.resolve("website/style.css"), "/* owner styling */");
    publish(blog, 1, "Old post", "Public legacy text");
    Files.delete(blog.resolve("articles.json"));
    build(root, "legacy");
    assertThat(root.resolve("legacy/index.html")).content().contains("Old post", "Public legacy");
    publish(blog, 2, "Second", "Two");
    publish(blog, 3, "Third", "Three");
    publish(blog, 4, "Fourth", "Four");
    build(root, "new");
    assertThat(root.resolve("new/index.html")).content()
        .containsSubsequence("Fourth", "Third", "Second").doesNotContain("Old post");
    final String article = publish(blog, 4, "Fixed <title>", "$& <script>" + "x".repeat(200));
    final DreamPostDbo accepted = new DreamPostDbo(UUID.randomUUID(), Instant.now(), Action.CREATE,
        Kind.INSTRUCTIONS, Optional.of("A public finding"));
    final DreamPostDbo automatic = new DreamPostDbo(UUID.randomUUID(), Instant.now(), Action.UPDATE,
        Kind.LESSON);
    write(blog, renderer.index(catalog, List.of(accepted, automatic)));
    build(root, "second");
    assertThat(root.resolve("second/index.html")).content()
        .doesNotContain("A public finding", "Created with");
    assertThat(root.resolve("second/devblog/index.html")).content().contains(accepted.path(),
        "dream-" + automatic.id());
    assertThat(root.resolve("second/devblog/" + accepted.path())).content()
        .contains("A public finding", "canai-revision", "../trail-guide.html");
    assertThat(root.resolve("second/" + accepted.path())).content().contains("A public finding");
    assertThat(home).content().isEqualTo(custom);
    assertThat(root.resolve("second/index.html")).content()
        .contains("About Summit", "Trail guide", "devblog/" + article, "4 Dec 2026", "…")
        .containsOnlyOnce("Fixed").doesNotContain("<script>", "Fourth", "x".repeat(160));
    assertThat(root.resolve("second/devblog/" + article)).content()
        .containsOnlyOnce("Created with <a href=\"https://www.tubalabs.org/Canai2/\">Canai</a>")
        .contains("../../../trail-guide.html", "../../blog.css", "../../index.html");
    assertThat(root.resolve("second/style.css")).content().isEqualTo("/* owner styling */");
    assertThat(root.resolve("second/devblog/private.txt")).doesNotExist();
    assertThat(root.resolve("second/build.mjs")).doesNotExist();
  }

  private String publish(Path blog, int day, String title, String text) throws IOException {
    final TicketId ticket = new TicketId("CA-26120" + day + "-BP3FP4");
    final String path = (day == 1 ? "" : "2026/12/") + ticket + ".html";
    final Article article = new Article(ticket, title,
        OffsetDateTime.parse("2026-12-0" + day + "T09:00Z"), Status.TESTING, path, text);
    catalog.removeIf(row -> row.ticket().equals(ticket));
    catalog.add(article);
    final Iteration iteration = new Iteration(1, List.of(text), List.of(), List.of(),
        Optional.empty(), Excitement.AVERAGE);
    write(blog, renderer.render(new ReportSnapshot(1, article, catalog, List.of(iteration),
        Optional.empty(), Optional.empty())));
    return path;
  }

  private void write(Path blog, Map<String, byte[]> assets) throws IOException {
    for (final Map.Entry<String, byte[]> file : assets.entrySet()) {
      final Path path = blog.resolve(file.getKey());
      Files.createDirectories(path.getParent());
      Files.write(path, file.getValue());
    }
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
