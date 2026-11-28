package org.tubalabs.canai.http;

import java.net.URI;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.tubalabs.canai.integration.git.GitCloneUrl;
import org.tubalabs.canai.integration.github.GitHubApp;
import org.tubalabs.canai.integration.github.GitHubAppException;
import org.tubalabs.canai.integration.github.GitHubRepository;

@Controller
@RequiredArgsConstructor
class BoardGitHubAccessController {
  private final GitHubApp githubApp;

  @GetMapping("/boards/github-access")
  ResponseEntity<String> open(@RequestParam(name = "gitPath", defaultValue = "") String gitPath) {
    try {
      final Optional<GitHubRepository> repository = GitCloneUrl.isValid(gitPath)
          ? GitHubRepository.fromCloneUrl(gitPath.strip()) : Optional.empty();
      final URI page = githubApp.accessPage(repository);
      return ResponseEntity.status(HttpStatus.FOUND).location(page)
          .cacheControl(CacheControl.noStore()).build();
    } catch (final IllegalArgumentException e) {
      return error(HttpStatus.BAD_REQUEST, e.getMessage());
    } catch (final GitHubAppException e) {
      return error(HttpStatus.BAD_GATEWAY, e.getMessage());
    }
  }

  private static ResponseEntity<String> error(HttpStatus status, String message) {
    return ResponseEntity.status(status).contentType(MediaType.TEXT_PLAIN)
        .cacheControl(CacheControl.noStore()).body(message);
  }
}
