package org.tubalabs.canai.board.ticket.persistence;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.persistence.files.TicketActivityDbo;
import org.tubalabs.canai.board.ticket.persistence.files.TicketActivityFile;
import org.tubalabs.canai.board.ticket.persistence.files.TicketFiles;
import org.tubalabs.canai.board.ticket.persistence.files.TicketNotice;
import org.tubalabs.canai.board.ticket.persistence.files.TicketYaml;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocument;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocuments;
import org.tubalabs.canai.board.ticket.release.CandidateTicketDbo;
import org.tubalabs.canai.board.ticket.work.ReleaseMemberDbo;

/** Parse only declared records. Even an upload named request.txt must remain opaque. */
final class TicketLoader {
  private final TicketBoard board;
  private final Map<String, Map<String, TicketDocument<?>>> documents = new HashMap<>();
  private final String interviews;
  private final String attempts;
  private final String images;
  private final TicketDocument<ReleaseMemberDbo> members;

  TicketLoader(TicketBoard board, TicketDocuments formats) {
    this.board = board;
    interviews = formats.interviewRounds().folder();
    attempts = formats.subtaskAttempts().folder();
    images = formats.subtaskImages().folder();
    members = formats.releaseMembers();
    for (final TicketDocument<?> document : formats.children()) {
      documents.computeIfAbsent(document.folder(), key -> new HashMap<>())
          .put(document.metadata(), document);
    }
  }

  CachedTicket load(Path directory, CachedTicket previous, boolean reload) throws IOException {
    final TicketFiles files = board.files();
    files.requireDirectory(directory);
    final TicketFiles scanned = files.snapshot(directory, reload);
    final TicketTree tree = TicketTree.scan(scanned, directory, directory.resolve(attempts),
        directory.resolve(images));
    if (previous != null && tree.unchanged(previous.tree())) {
      return previous;
    }
    final TicketMetadata header = board.headers.read(scanned, directory);
    final Map<Path, Object> records = new HashMap<>();
    for (final Path file : tree.files().keySet()) {
      if (previous != null && previous.records().containsKey(file)
          && previous.tree().files().get(file).fileKey() == tree.files().get(file).fileKey()) {
        records.put(file, previous.records().get(file));
      } else {
        read(scanned, directory, file, records, header.completed().isPresent());
      }
    }
    return new CachedTicket(directory, UUID.randomUUID(), header, tree, Map.copyOf(records),
        memberships(directory, header, tree, records), scanned.snapshotChange(),
        scanned.snapshotNotice().orElseGet(() ->
            new TicketNotice(1, header.created().toInstant(), TicketNotice.Kind.REGISTERED)));
  }

  private List<ReleaseMemberDbo> memberships(Path directory, TicketMetadata header,
      TicketTree tree, Map<Path, Object> records) throws IOException {
    final Path folder = directory.resolve(members.folder());
    final List<Path> children = tree.directories().getOrDefault(folder, List.of());
    if (header.type() != TicketType.RELEASE_CANDIDATE) {
      if (!children.isEmpty()) {
        throw new IOException("Unexpected release members on an ordinary ticket.");
      }
      return List.of();
    }
    final List<ReleaseMemberDbo> result = new ArrayList<>();
    for (final Path child : children) {
      if (!(records.get(child.resolve(members.metadata())) instanceof ReleaseMemberDbo member)
          || !header.id().equals(member.ticketId())
          || !child.getFileName().toString().equals(member.id().toString())) {
        throw new IOException("Missing or misplaced release member.");
      }
      result.add(member);
    }
    // Older candidates have no test snapshots. Where present, each must have a member.
    for (final Object record : records.values()) {
      if (record instanceof CandidateTicketDbo card
          && (card.id() == null || !header.id().equals(card.ticketId())
              || !(records.get(folder.resolve(card.id().toString()).resolve(members.metadata()))
              instanceof ReleaseMemberDbo member) || !member.included().equals(card.member()))) {
        throw new IOException("Missing membership for a candidate test snapshot.");
      }
    }
    return List.copyOf(result);
  }

  private void read(TicketFiles files, Path root, Path file, Map<Path, Object> records,
      boolean archived) throws IOException {
    final String name = file.getFileName().toString();
    final Path parent = file.getParent();
    if (parent.equals(root)) {
      if (name.equals("description.md") || name.equals("design.md")) {
        records.put(file, files.text(file));
      } else if (name.equals(TicketActivityFile.NAME)) {
        records.put(file, TicketYaml.read(files, file, TicketActivityDbo.class));
      }
      return;
    }
    final String folder = parent.getParent().getFileName().toString();
    if (folder.equals(interviews)) {
      if (name.equals("metadata.yml")) {
        records.put(file, TicketYaml.read(files, file, ObjectNode.class));
      } else if (name.equals("question.md") || name.equals("answer.md")) {
        records.put(file, files.text(file));
      }
      return;
    }
    final TicketDocument<?> document = documents.getOrDefault(folder, Map.of()).get(name);
    if (document != null) {
      final Object record = document.read(files, parent);
      records.put(file, archived ? CachedPrompt.archive(record) : record);
    }
  }
}
