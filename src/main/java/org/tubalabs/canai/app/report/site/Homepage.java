package org.tubalabs.canai.app.report.site;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;
import org.springframework.web.util.UriUtils;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.settings.BlogSettingsDbo;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.integration.github.GitHubRepository;
import org.tubalabs.canai.integration.github.HomepageResult;
import org.tubalabs.canai.integration.github.HomepageReview;
import org.tubalabs.canai.integration.github.WebsiteRepository;

@Service
@RequiredArgsConstructor
public class Homepage {
  private final BoardSettingsManager settings;
  private final WebsiteRepository website;

  public HomepageReview review(BoardBaseDbo board) throws IOException {
    final BlogSettingsDbo blog = enabled(board);
    return website.review(repository(blog.destination()), sources(board, blog));
  }

  public HomepageResult install(BoardBaseDbo board, Optional<HomepageReview> approved)
      throws IOException {
    synchronized (settings.branchLock(board)) {
      final BlogSettingsDbo blog = enabled(board);
      final GitHubRepository target = repository(blog.destination());
      if (approved.isPresent() && !approved.get().repository().equals(
          target.owner() + "/" + target.name())) {
        throw new IllegalArgumentException("Publishing repository changed. Review again.");
      }
      return website.install(target, sources(board, blog), approved);
    }
  }

  private BlogSettingsDbo enabled(BoardBaseDbo board) throws IOException {
    final BlogSettingsDbo blog = settings.blog(board);
    if (!blog.publish() || !blog.integrated()) {
      throw new IllegalArgumentException("Enable integrated publishing and save first.");
    }
    return blog;
  }

  public byte[] download(BoardBaseDbo board) throws IOException {
    final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (final ZipOutputStream zip = new ZipOutputStream(bytes)) {
      final Map<String, String> files = sources(board, settings.blog(board));
      for (final Map.Entry<String, String> source : files.entrySet()) {
        zip.putNextEntry(new ZipEntry(source.getKey()));
        zip.write(source.getValue().getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
      }
    }
    return bytes.toByteArray();
  }

  private static GitHubRepository repository(String url) {
    return Optional.ofNullable(url).flatMap(GitHubRepository::fromCloneUrl)
        .orElseThrow(() -> new IllegalArgumentException("Register a GitHub repository first."));
  }

  private Map<String, String> sources(BoardBaseDbo board, BlogSettingsDbo blog) throws IOException {
    final GitHubRepository target = repository(blog.destination());
    final String link = switch (blog.homepageLink()) {
      case NONE -> "";
      case OTHER -> anchor(blog.otherUrl().orElseThrow(), "Project link");
      case SOURCE -> anchor(root(repository(board.gitPath())), "View on GitHub");
      case TESTING -> {
        final String branch = settings.loadBranches(board).testingBranch().orElseThrow(
            () -> new IllegalArgumentException("Set a testing branch in Board settings first."));
        yield anchor(root(repository(board.gitPath())) + "/tree/"
            + UriUtils.encodePath(branch, StandardCharsets.UTF_8), "Testing branch");
      }
    };
    return sources(target, link);
  }

  private static String root(GitHubRepository source) {
    return "https://github.com/" + source.owner() + "/" + source.name();
  }

  private static String anchor(String url, String label) {
    return "<a href=\"" + HtmlUtils.htmlEscape(url) + "\">" + label + " &#8599;</a>";
  }

  static Map<String, String> sources(GitHubRepository repository, String link) throws IOException {
    final Map<String, String> files = new LinkedHashMap<>();
    for (final String name : List.of("index.html", "style.css", "build.mjs", "canai-site.txt",
        "canai-pages.yml")) {
      final String path = name.endsWith(".yml") ? ".github/workflows/" : "website/";
      final String template = new ClassPathResource("homepage/" + name)
          .getContentAsString(StandardCharsets.UTF_8);
      files.put(path + name, template.replace("@owner@", repository.owner())
          .replace("@project@", repository.name()).replace("@repository-link@", link));
    }
    return files;
  }
}
