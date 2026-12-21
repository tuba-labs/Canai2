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
    final GitHubRepository repository = destination(board);
    return website.review(repository, sources(repository));
  }

  public HomepageResult install(BoardBaseDbo board, Optional<HomepageReview> approved)
      throws IOException {
    final GitHubRepository repository = destination(board);
    return website.install(repository, sources(repository), approved);
  }

  private GitHubRepository destination(BoardBaseDbo board) throws IOException {
    final BlogSettingsDbo blog = settings.blog(board);
    if (!blog.publish() || !blog.integrated()) {
      throw new IllegalArgumentException("Enable integrated publishing and save first.");
    }
    return repository(board);
  }

  public byte[] download(BoardBaseDbo board) throws IOException {
    final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (final ZipOutputStream zip = new ZipOutputStream(bytes)) {
      for (final Map.Entry<String, String> source : sources(repository(board)).entrySet()) {
        zip.putNextEntry(new ZipEntry(source.getKey()));
        zip.write(source.getValue().getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
      }
    }
    return bytes.toByteArray();
  }

  private static GitHubRepository repository(BoardBaseDbo board) {
    return Optional.ofNullable(board.gitPath()).flatMap(GitHubRepository::fromCloneUrl)
        .orElseThrow(() -> new IllegalArgumentException("Register a GitHub repository first."));
  }

  static Map<String, String> sources(GitHubRepository repository) throws IOException {
    final Map<String, String> files = new LinkedHashMap<>();
    for (final String name : List.of("index.html", "style.css", "build.mjs", "canai-site.txt",
        "canai-pages.yml")) {
      final String path = name.endsWith(".yml") ? ".github/workflows/" : "website/";
      final String template = new ClassPathResource("homepage/" + name)
          .getContentAsString(StandardCharsets.UTF_8);
      files.put(path + name, template.replace("@owner@", repository.owner())
          .replace("@project@", repository.name()));
    }
    return files;
  }
}
