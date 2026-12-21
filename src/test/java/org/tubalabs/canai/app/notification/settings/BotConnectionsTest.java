package org.tubalabs.canai.app.notification.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.tubalabs.canai.app.notification.settings.BotConnections.View;
import org.tubalabs.canai.app.notification.settings.Destination.Subscriptions;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.YamlSettingsStore;
import org.tubalabs.canai.integration.notification.BotVerification;
import org.tubalabs.canai.integration.notification.NotificationProvider.Access;
import org.tubalabs.canai.integration.notification.discord.DiscordFixture;
import org.tubalabs.canai.integration.notification.slack.SlackFixture;
import org.tubalabs.canai.tools.RepositoryYaml;

@Tag("automated-integration")
class BotConnectionsTest {
  private final BotVerification verification = mock(BotVerification.class);
  @TempDir
  Path root;
  private BotConnections bots;
  private NotificationSettings settings;

  private void restart() throws Exception {
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory("", root.toString());
    final YamlSettingsStore yaml = new YamlSettingsStore(RepositoryYaml.builder().build());
    bots = new BotConnections(new BotConnectionRepository(runtime, yaml), verification,
        ignored -> {});
    settings = NotificationFixture.settings(runtime, yaml, new DiscordFixture().provider(),
        new SlackFixture().provider());
  }

  @ParameterizedTest
  @CsvSource({"Discord,123,456", "Slack,C123,G456"})
  void rotatesOnceWithoutCopyingSecretsOrChangingChannels(String provider, String publicId,
      String privateId) throws Exception {
    restart();
    final String prefix = provider.equals("Slack") ? "xoxb-" : "discord.";
    when(verification.identity(provider, prefix + "first")).thenReturn("bot");
    when(verification.identity(provider, prefix + "second")).thenReturn("bot");
    when(verification.identity(provider, prefix + "other")).thenReturn("other");
    bots.save("team", Optional.empty(), Optional.empty(), provider, "Updates", prefix + "first");
    final View bot = bots.list("team").getFirst();
    final Destination news = new Destination(UUID.randomUUID(), "News", provider, true,
        Subscriptions.builder().publication(true).build());
    final Destination alerts = new Destination(UUID.randomUUID(), "Alerts", provider, false,
        Subscriptions.builder().manualTest(true).build(), "https://canai.example");
    settings.save("team", news, Optional.empty(), new Access(publicId, ""), false,
        Optional.of(bot.id()));
    settings.save("team", alerts, Optional.empty(), new Access(privateId, ""), false,
        Optional.of(bot.id()));
    assertThatThrownBy(() -> settings.removeBot("team", bot.id(), bot.revision()))
        .hasMessageContainingAll("News", "Alerts");
    assertThatThrownBy(() -> update(bot, prefix + "other")).hasMessageNotContaining(prefix);
    assertThat(bots.list("team")).containsExactly(bot);
    update(bot, "");
    restart();
    assertThat(settings.target("team", news.id()).orElseThrow().access().credential())
        .isEqualTo(prefix + "first");
    assertThatThrownBy(() -> update(bot, prefix + "second")).hasMessageContaining("Reopen");
    update(bots.list("team").getFirst(), prefix + "second");
    restart();
    assertThat(settings.target("team", news.id()).orElseThrow().access())
        .isEqualTo(new Access(publicId, prefix + "second"));
    assertThat(settings.target("team", alerts.id()).orElseThrow().access())
        .isEqualTo(new Access(privateId, prefix + "second"));
    for (final Destination item : List.of(news, alerts)) {
      assertThat(settings.target("team", item.id()).orElseThrow().destination()).isEqualTo(item);
      final Path file = root.resolve("notifications/destinations/boards/team/" + item.id() + ".yml");
      assertThat(Files.readString(file)).contains(bot.id().toString()).doesNotContain(prefix);
    }
    assertThat(bots.list("team").toString()).doesNotContain(prefix);
  }

  private void update(View bot, String token) throws IOException {
    bots.save("team", Optional.of(bot.id()), Optional.of(bot.revision()), bot.provider(),
        "New name", token);
  }
}
