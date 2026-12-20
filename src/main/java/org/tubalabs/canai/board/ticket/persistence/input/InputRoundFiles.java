package org.tubalabs.canai.board.ticket.persistence.input;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.persistence.files.TicketFiles;
import org.tubalabs.canai.board.ticket.persistence.files.TicketYaml;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocument;
import org.tubalabs.canai.board.ticket.persistence.records.TicketRecordStore;

record InputRoundFiles(TicketRecordStore board, TicketDocument<TicketInputDbo> document,
                       String questionFolder) {
  Path directory(Path ticket, UUID round) {
    return ticket.resolve(document.folder()).resolve(round.toString());
  }

  Optional<Stored> find(Path ticket, UUID round) {
    final Path dir = directory(ticket, round);
    return board.read(dir, () -> board.files().directory(dir)
        ? Optional.of(read(ticket, dir)) : Optional.empty());
  }

  List<Stored> history(Path ticket) {
    final Path parent = ticket.resolve(document.folder());
    return board.read(parent, () -> {
      final List<Stored> rounds = new ArrayList<>();
      final Set<Long> sequences = new HashSet<>();
      for (final Path dir : board.files().entries(parent)) {
        final Stored stored = board.read(dir, () -> read(ticket, dir));
        if (!sequences.add(stored.round().sequence())) {
          throw new IOException("Duplicate interview round sequence.");
        }
        rounds.add(stored);
      }
      rounds.sort(Comparator.comparingLong(stored -> stored.round().sequence()));
      return List.copyOf(rounds);
    });
  }

  private Stored read(Path ticket, Path dir) throws IOException {
    final UUID id = TicketFields.uuid(dir.getFileName().toString());
    final TicketFiles files = board.files();
    final Path header = dir.resolve(document.metadata());
    final ObjectNode fields = files.record(header, ObjectNode.class,
        () -> TicketYaml.read(files, header, ObjectNode.class));
    final boolean legacy = fields.has("resumed");
    final TicketInputDbo round = legacy
        ? LegacyInput.round(files, dir, fields, questionFolder)
        : TicketYaml.bind(fields, document.type());
    if (!round.ticketId().equals(TicketFiles.ticketId(ticket)) || !round.id().equals(id)) {
      throw new IOException("Interview round identity differs from its directory.");
    }
    return new Stored(round, legacy);
  }

  record Stored(TicketInputDbo round, boolean legacy) {
  }
}
