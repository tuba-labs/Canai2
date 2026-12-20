package org.tubalabs.canai.app.report.site;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.report.BlogLocation;
import org.tubalabs.canai.app.settings.BlogSettingsDbo;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.integration.git.PagesBranch;
import org.tubalabs.canai.integration.github.GitHubRepository;

@Service
@RequiredArgsConstructor
public class Homepage {
  private final BoardSettingsManager settings;
  private final BoardBaseService boards;
  private final PagesBranch pages;

  public boolean create(BoardBaseDbo board) throws IOException {
    final BlogSettingsDbo blog = settings.blog(board);
    if (!blog.publish() || !blog.integrated()) {
      throw new IllegalArgumentException("Enable integrated publishing and save first.");
    }
    final GitHubRepository repository = repository(board);
    return pages.installHomepage(BlogLocation.site(boards.boardCheckoutDirectory(board), board),
        boards.publicationRemote(board), sources(repository));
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
    return GitHubRepository.fromCloneUrl(board.gitPath()).orElseThrow(() ->
        new IllegalArgumentException("Register a GitHub repository first."));
  }

  static Map<String, String> sources(GitHubRepository repository) throws IOException {
    final Map<String, String> files = new LinkedHashMap<>();
    for (final String name : List.of("index.html", "style.css")) {
      final String template = new ClassPathResource("homepage/" + name)
          .getContentAsString(StandardCharsets.UTF_8);
      files.put(name, template.replace("@owner@", repository.owner())
          .replace("@project@", repository.name()));
    }
    files.put("canai-site.txt", PagesBranch.SITE_MARKER + "\n");
    files.put(".nojekyll", "");
    return files;
  }
}
