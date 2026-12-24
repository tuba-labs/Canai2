package org.tubalabs.canai.board.ticket.persistence.files;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentDbo;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.persistence.input.LegacyInput;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocument;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocuments;
import org.tubalabs.canai.board.ticket.report.ReportImageDbo;
import org.tubalabs.canai.board.ticket.subtask.SubtaskImageDbo;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalTestDbo;

/** Validate the replay through the same record codecs used by ticket services. */
record ImportValidation(TicketFiles files, TicketProjection view) {
  void verify(Path location) throws IOException {
    final Path root = view.root();
    final TicketId id = TicketFiles.ticketId(root);
    final Set<String> expected = new HashSet<>();
    final TicketDocuments formats = new TicketDocuments();
    final List<TicketDocument<?>> documents = formats.children();
    final ObjectNode core = TicketYaml.read(files, root.resolve("ticket.yml"), ObjectNode.class);
    // Validate legacy headers without persisting a choice of board defaults.
    for (final String engine : List.of("suggestedDesignEngine", "suggestedImplementationEngine")) {
      if (!core.hasNonNull(engine)) {
        core.putObject(engine).put("mode", "default").put("effort", "HIGH");
      }
      if (core.get(engine) instanceof ObjectNode fields && !fields.hasNonNull("harness")) {
        fields.put("harness", "default");
      }
    }
    if (!core.has("skipDesign")) {
      core.put("skipDesign", false);
    }
    if (!core.has("aiTests")) {
      core.put("aiTests", false);
    }
    final TicketMetadata header = TicketYaml.bind(core, TicketMetadata.class);
    final Path collection = location.getParent();
    final boolean yolo = collection.endsWith("yolo_done") || collection.endsWith("tickets")
        && !collection.getParent().endsWith(org.tubalabs.canai.tools.CanaiDirectory.NAME);
    if (!header.id().equals(id) || yolo != (header.type() == TicketType.YOLO)
        || header.completed().map(time -> !collection.endsWith("yolo_done")
            && !collection.endsWith(java.time.YearMonth.from(time).toString()))
            .orElse(!collection.endsWith("tickets"))) {
      throw new IOException("Wrong ticket ID, storage area or completion month at " + location);
    }
    header.withDescription(files.text(root.resolve("description.md")));
    TicketActivityFile.read(files, root);
    final Set<String> unclaimed = new HashSet<>(view.state().text().keySet());
    unclaimed.removeAll(List.of("ticket.yml", "description.md", "design.md", "activity.yml"));
    for (final String name : view.state().text().keySet()) {
      if (name.contains("/") && name.endsWith(".yml")) {
        final Path file = root.resolve(name);
        final Path parent = file.getParent();
        final String folder = parent.getParent().getFileName().toString();
        final Object data = read(file, folder, documents, unclaimed);
        if (data instanceof TicketChild child && (!child.ticketId().equals(id)
            || !child.id().toString().equals(parent.getFileName().toString()))) {
          throw new IOException("Child identity mismatch at " + file);
        }
        if (data instanceof TicketTestableGoalTestDbo result && (!result.ticketId().equals(id)
            || !parent.endsWith(Integer.toString(result.responseVersion()))
            || !parent.getParent().getParent().endsWith(result.goalId().toString()))) {
          throw new IOException("Test response mismatch at " + file);
        }
        if (folder.equals("prompts")) {
          files.requireFile(parent.resolve("request.yml"));
        }
        checkPayloads(parent, data, expected);
      }
    }
    if (!unclaimed.isEmpty()) {
      throw new IOException("Unrecognized or orphaned record " + unclaimed.iterator().next());
    }
    if (!view.state().binaries().keySet().equals(expected)) {
      throw new IOException("Unreferenced or missing binary at " + root);
    }
  }

  private Object read(Path file, String folder, List<TicketDocument<?>> documents,
      Set<String> unclaimed) throws IOException {
    unclaimed.remove(view.key(file));
    if (folder.equals("input") && file.endsWith("metadata.yml")) {
      final ObjectNode fields = TicketYaml.read(files, file, ObjectNode.class);
      if (fields.has("resumed")) {
        unclaimed.remove(view.key(file.resolveSibling("question.md")));
        unclaimed.remove(view.key(file.resolveSibling("answer.md")));
      }
      return fields.has("resumed")
          ? LegacyInput.round(files, file.getParent(), fields, "questions")
          : TicketYaml.bind(fields, TicketInputDbo.class);
    }
    for (final TicketDocument<?> document : documents) {
      if (folder.equals(document.folder()) && file.endsWith(document.metadata())) {
        for (final String name : document.content().values()) {
          unclaimed.remove(view.key(file.resolveSibling(name)));
        }
        return document.read(files, file.getParent());
      }
    }
    throw new IOException("Unknown ticket record " + file);
  }

  private void checkPayloads(Path folder, Object data, Set<String> expected)
      throws IOException {
    if (data instanceof TicketAttachmentDbo attachment) {
      final Path file = folder.resolve(attachment.storedFilename());
      expected.add(view.key(file));
      if (files.fileAttributes(file).size() != attachment.size()) {
        throw new IOException("Incorrect attachment length at " + file);
      }
    } else if (data instanceof ReportImageDbo image) {
      if (!ReportImageDbo.key(image.exchange(), image.filename()).equals(image.id())) {
        throw new IOException("Report image reference mismatch at " + folder);
      }
      expected.add(view.key(folder.resolve("image.png")));
    } else if (data instanceof SubtaskImageDbo image) {
      if (!SubtaskImageDbo.key(image.ticketId(), image.attempt(), image.position())
          .equals(image.id())) {
        throw new IOException("Subtask image reference mismatch at " + folder);
      }
      // Pending evidence can precede publication of its attempt.
      expected.add(view.key(folder.resolve("image.png")));
      expected.add(view.key(folder.resolve("thumbnail.png")));
    }
  }
}
