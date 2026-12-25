package org.tubalabs.canai.http.investigation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter.SseEventBuilder;
import org.tubalabs.canai.app.board.data.DisplayChanges;
import org.tubalabs.canai.app.board.data.DisplayChanges.Subscription;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.http.LiveView;

class DisplayFeedTest {
  @Test
  void consolidatesDuringSendAndUnsubscribesEvenWhenTheNextSendFails() throws Exception {
    final DisplayChanges changes = new DisplayChanges();
    final Set<String> boards = Set.of("board");
    final Subscription watch = changes.subscribe(boards);
    final DisplayChanges registry = mock(DisplayChanges.class);
    when(registry.subscribe(boards)).thenReturn(watch);
    final AtomicInteger latest = new AtomicInteger();
    final List<Integer> reads = new ArrayList<>();
    final LiveView view = new LiveView(boards, () -> {
      final int pinned = latest.get();
      reads.add(pinned);
      return Optional.of(pinned);
    });
    final SseEmitter emitter = mock(SseEmitter.class);
    doAnswer(call -> {
      if (reads.size() == 2) {
        throw new IOException("Disconnected");
      }
      for (int index = 0; index < 100; index++) {
        latest.incrementAndGet();
        changes.signal("board");
      }
      return null;
    }).when(emitter).send(any(SseEventBuilder.class));
    final DisplayFeed feed = new DisplayFeed(registry, new RestartAdmission(), view);
    assertThatThrownBy(() -> feed.follow(emitter, "board:board", () -> true))
        .isInstanceOf(IOException.class).hasMessage("Disconnected");
    assertThat(reads).containsExactly(0, 100);
    changes.signal("board");
    assertThat(watch.await(0)).isFalse();
  }
}
