package org.tubalabs.canai.app.report;

import java.io.IOException;
import org.tubalabs.canai.integration.github.GitHubAppException;

final class WebsiteBuildException extends IOException {
  WebsiteBuildException(GitHubAppException cause) {
    super("Blog content published. Website build request unconfirmed. Check GitHub App "
        + "installation and Contents write access. Retrying in one minute.", cause);
  }
}
