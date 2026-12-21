package org.tubalabs.canai.app.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.app.settings.BlogSettingsDbo;
import org.tubalabs.canai.board.ticket.TicketId;

class BlogLocationTest {
  @Test
  void preservesStandaloneUrlsAndHandlesBothKindsOfPagesSite() {
    final TicketId id = new TicketId("CA-261220-BP3FP4");
    final BlogSettingsDbo legacy = new BlogSettingsDbo("git@github.com:Team/App.git",
        true, false, false, Optional.empty());
    assertThat(BlogLocation.url(legacy, id)).hasToString("https://team.github.io/App/" + id
        + ".html");
    final BlogSettingsDbo integrated = legacy.toBuilder().integrated(true).build();
    assertThat(BlogLocation.url(integrated, id))
        .hasToString("https://team.github.io/App/devblog/2026/12/" + id + ".html");
    final BlogSettingsDbo organization = integrated.toBuilder()
        .repository("https://github.com/Team/team.github.io").build();
    assertThat(BlogLocation.url(organization, id))
        .hasToString("https://team.github.io/devblog/2026/12/" + id + ".html");
  }
}
