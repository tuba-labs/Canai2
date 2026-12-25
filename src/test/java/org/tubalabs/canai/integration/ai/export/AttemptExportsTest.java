package org.tubalabs.canai.integration.ai.export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.integration.ai.export.AttemptExports.Metadata;
import org.tubalabs.canai.integration.ai.export.ExportRequest.Format;

class AttemptExportsTest {
  @Test
  void replayedMediaKeepsItsDownloadIdOnlyWithinTheSameAttempt() throws IOException {
    final ExportStorage storage = new ExportStorage(8, 12, 16);
    final UUID attempt = UUID.randomUUID();
    final Metadata file;
    try (final AttemptExports first = storage.open(attempt)) {
      first.register("png", "image/png", new ByteArrayInputStream(new byte[]{1}), input -> {});
      file = first.media().getFirst();
    }
    try (final AttemptExports resumed = storage.open(attempt);
         final AttemptExports other = storage.open()) {
      resumed.register("png", "image/png", new ByteArrayInputStream(new byte[]{1}), input -> {});
      other.register("png", "image/png", new ByteArrayInputStream(new byte[]{1}), input -> {});
      assertThat(resumed.media()).containsExactly(file);
      assertThat(other.media().getFirst().fileId()).isNotEqualTo(file.fileId());
    }
  }

  @Test
  void checksOwnershipNameAndLifetimeEvenForSimultaneousAttempts() throws IOException {
    final ExportStorage storage = new ExportStorage(8, 12, 16);
    final AttemptExports owner = storage.open();
    final Metadata file;
    try (owner; final AttemptExports other = storage.open()) {
      file = owner.generate(sequence(8), Stream::empty);
      assertThatThrownBy(() -> other.collect(file.fileId(), file.name()))
          .isInstanceOf(ExportException.class);
      assertThatThrownBy(() -> owner.collect(file.fileId(), "other.bin"))
          .isInstanceOf(ExportException.class);
      assertThat(owner.collect(file.fileId(), file.name()).readAllBytes())
          .containsExactly(254, 1, 4, 7, 10, 13, 16, 19);
    }
    assertThatThrownBy(() -> owner.collect(file.fileId(), file.name()))
        .isInstanceOf(ExportException.class);
    assertThatThrownBy(() -> owner.generate(sequence(1), Stream::empty))
        .isInstanceOf(ExportException.class);
  }

  @Test
  void enforcesFileRunAndCountLimitsAndOnlyChargesSuccessfulOutputs() throws IOException {
    final ExportStorage storage = new ExportStorage(8, 12, 24);
    try (final AttemptExports attempt = storage.open()) {
      assertThatThrownBy(() -> attempt.generate(sequence(9), Stream::empty))
          .isInstanceOf(ExportException.class);
      attempt.generate(sequence(8), Stream::empty);
      assertThatThrownBy(() -> attempt.generate(sequence(5), Stream::empty))
          .isInstanceOf(ExportException.class);
      attempt.generate(sequence(4), Stream::empty);
      assertThatThrownBy(() -> attempt.generate(sequence(1), Stream::empty))
          .isInstanceOf(ExportException.class);
    }
    try (final AttemptExports attempt = storage.open()) {
      for (int i = 0; i < 10; i++) {
        attempt.generate(sequence(1), Stream::empty);
      }
      assertThatThrownBy(() -> attempt.generate(sequence(1), Stream::empty))
          .hasMessageContaining("No more files");
    }
  }

  @Test
  void shortTranscriptReservesOnlyItsEncodedLength() throws IOException {
    final ExportStorage storage = new ExportStorage(6, 6, 6);
    try (final AttemptExports attempt = storage.open()) {
      final ExportRequest text = new ExportRequest("chat.txt", Format.DISCUSSION, null, null, null);
      assertThat(attempt.generate(text, () -> Stream.of("x")).size()).isEqualTo(3);
      assertThat(attempt.generate(sequence(3), Stream::empty).size()).isEqualTo(3);
    }
  }

  @Test
  void rollsBackPartialWritesWhenTheSharedPoolOrUtf8ByteLimitIsReached() throws IOException {
    final ExportStorage storage = new ExportStorage(10000, 20000, 12000);
    final ExportRequest text = new ExportRequest("chat.txt", Format.DISCUSSION, null, null, null);
    try (final AttemptExports first = storage.open()) {
      assertThatThrownBy(() -> first.generate(text, () -> Stream.of("é".repeat(5000))))
          .isInstanceOf(ExportException.class).hasMessageContaining("byte limit");
      first.generate(sequence(3000), Stream::empty);
      try (final AttemptExports other = storage.open()) {
        assertThatThrownBy(() -> other.generate(sequence(9001), Stream::empty))
            .hasMessageContaining("storage is full");
        other.generate(sequence(9000), Stream::empty);
      }
    }
    try (final AttemptExports next = storage.open()) {
      next.generate(sequence(10000), Stream::empty);
      next.generate(sequence(2000), Stream::empty);
    }
  }

  private static ExportRequest sequence(int count) {
    return new ExportRequest("pattern.bin", Format.SEQUENCE, count, 254, 3);
  }
}
