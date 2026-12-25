package org.tubalabs.canai.app.notification.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.app.notification.settings.Destination.Subscriptions;
import org.tubalabs.canai.board.ticket.report.Excitement;
import org.tubalabs.canai.integration.notification.Notification.Event;
import org.tubalabs.canai.tools.RepositoryYaml;

class DestinationTest {
  @Test
  void existingDestinationsKeepOnlyTheirOriginalSubscriptions() throws IOException {
    final DestinationDbo legacy = RepositoryYaml.builder().build().readValue("""
        board: team
        destination:
          id: 41414141-4141-4141-8141-414141414141
          name: Announcements
          provider: Simulation
          enabled: true
          events:
            publication: true
            approval: false
            rejection: false
            resubmission: false
            withdrawal: false
            hookFailure: true
        route: 41414141-4141-4141-8141-414141414142
        revision: 41414141-4141-4141-8141-414141414143
        access:
          address: ""
          credential: ""
        """, DestinationDbo.class);
    assertThat(legacy.destination().events().includeTestUrl()).isEmpty();
    assertThat(legacy.destination().events().starts()).isEmpty();
    assertThat(legacy.destination().canaiUrl()).isEmpty();
    assertThat(legacy.destination().events().levels())
        .containsExactlyInAnyOrder(Excitement.values());
    assertThat(Event.values()).filteredOn(legacy.destination().events()::includes)
        .containsExactlyInAnyOrder(Event.PUBLICATION, Event.HOOK_FAILURE, Event.TEST);
  }

  @Test
  void rejectsNonWebAndSensitiveAddressesWithoutEchoingInput() {
    for (final String address : List.of("javascript:private", "//private.example", "file:/private",
        "https://user:private@example.org", "https://host/?token=private",
        "https://host/#private", "https://host/private path", "https://host:98765/private")) {
      assertThatThrownBy(() -> new Destination(UUID.randomUUID(), "Operations", "Simulation",
          true, Subscriptions.builder().needsInput(true).build(), address))
          .isInstanceOf(IllegalArgumentException.class).hasMessageNotContaining("private");
    }
  }
}
