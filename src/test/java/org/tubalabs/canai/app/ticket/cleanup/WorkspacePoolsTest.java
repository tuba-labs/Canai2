package org.tubalabs.canai.app.ticket.cleanup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardProjectTrust;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.BoardSettingsDbo;

class WorkspacePoolsTest {
  @Test
  void appliesCurrentTicketCapacityWithoutLosingTheBoardsPreference() throws IOException {
    final BoardSettingsManager settings = mock(BoardSettingsManager.class);
    final BoardProjectTrust trust = mock(BoardProjectTrust.class);
    final WorkspacePools pools = new WorkspacePools(new CanaiRuntimeDirectory(".", ""),
        settings, trust);
    final BoardBaseDbo board = new BoardBaseDbo("team", "Team", "local", null);
    final Path source = Path.of("checkout");
    final BoardSettingsDbo preference = BoardSettingsDbo.builder()
        .workspacePoolSize(Optional.of(4)).build();
    final BoardSettingsDbo scheduling = BoardSettingsDbo.builder()
        .writeParallelism(Optional.of(2)).readOnlyParallelism(Optional.of(1)).build();
    when(settings.boardOverrides(board)).thenReturn(preference);
    when(settings.loadScheduling()).thenReturn(scheduling);
    assertThat(pools.forBoard(board, source).limit()).isEqualTo(2);
    assertThat(pools.forBoard(board, source).trust()).isSameAs(trust);

    when(settings.loadScheduling()).thenReturn(scheduling.toBuilder()
        .writeParallelism(Optional.of(6)).build());
    assertThat(pools.forBoard(board, source).limit()).isEqualTo(4);
    when(settings.boardOverrides(board)).thenReturn(preference.toBuilder()
        .workspacePoolSize(Optional.of(0)).build());
    assertThat(pools.forBoard(board, source).limit()).isZero();
  }
}
