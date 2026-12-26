package org.tubalabs.canai.board.investigation;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.CardColor;
import org.tubalabs.canai.board.investigation.InvestigationPromotion.Registration;
import org.tubalabs.canai.board.investigation.InvestigationPromotion.Selection;
import org.tubalabs.canai.board.prompts.TicketRewriteDraft;
import org.tubalabs.canai.board.ticket.Maintenance;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptAttempt;
import org.tubalabs.canai.integration.ai.EngineChoice;

/** Extra input from the full registration form, retained if publication is interrupted. */
@RequiredArgsConstructor
final class PromotionEditor {
  private final InvestigationFiles files;
  private final Path directory;

  void save(UUID owner, Registration edit) throws IOException {
    final TicketDraft draft = edit.draft();
    int index = 0;
    for (final TicketId link : edit.links()) {
      files.save(directory.resolve("links").resolve(index++ + ".yml"), link);
    }
    int references = 0;
    for (final TicketId link : edit.see()) {
      files.save(directory.resolve("see").resolve(references++ + ".yml"), link);
    }
    new InvestigationAttachments(files).stage(directory, owner, edit.uploads());
    int position = 0;
    for (final TicketPromptAttempt attempt : edit.rewrite().history()) {
      files.save(directory.resolve("attempts").resolve(position++ + ".yml"), attempt);
    }
    files.save(directory.resolve("editor.yml"), new Fields(draft.priority(), draft.branchSuffix(),
        draft.designEngine(), draft.implementationEngine(), index, position, edit.uploads().size(),
        draft.type(), draft.maintenance().orElse(null), draft.color().orElse(null), references));
  }

  Optional<Registration> read(PromotionDbo receipt, Selection selection) throws IOException {
    final Path path = directory.resolve("editor.yml");
    if (!files.regular(path)) {
      return Optional.empty();
    }
    final Fields fields = files.read(path, Fields.class);
    final TicketDraft draft = TicketDraft.builder().title(selection.title()).text(selection.text())
        .priority(fields.priority()).branchSuffix(fields.branchSuffix()).ready(selection.ready())
        .skipDesign(selection.skipDesign()).aiTests(selection.aiTests())
        .type(fields.type()).maintenance(Optional.ofNullable(fields.maintenance()))
        .color(Optional.ofNullable(fields.color()))
        .designEngine(fields.design())
        .implementationEngine(fields.implementation()).build();
    final List<TicketId> links = new ArrayList<>();
    for (int index = 0; index < fields.links(); index++) {
      links.add(files.read(directory.resolve("links").resolve(index + ".yml"), TicketId.class));
    }
    final List<TicketId> see = new ArrayList<>();
    for (int index = 0; index < fields.references(); index++) {
      see.add(files.read(directory.resolve("see").resolve(index + ".yml"), TicketId.class));
    }
    final List<TicketAttachmentUpload> uploads = new ArrayList<>();
    for (final InvestigationFileDbo file :
        new InvestigationAttachments(files).list(directory, receipt.id())) {
      final Path content = directory.resolve("attachments").resolve(file.id().toString())
          .resolve("content");
      uploads.add(new TicketAttachmentUpload(file.id(), file.name(), file.mediaType(),
          () -> files.input(content), OptionalLong.of(file.size())));
    }
    final List<TicketPromptAttempt> history = new ArrayList<>();
    final Path attempts = directory.resolve("attempts");
    if (uploads.size() != fields.uploads()) {
      throw new IOException("Incomplete ticket uploads.");
    }
    for (int position = 0; position < fields.attempts(); position++) {
      history.add(files.read(attempts.resolve(position + ".yml"), TicketPromptAttempt.class));
    }
    return Optional.of(new Registration(selection, draft, links, uploads,
        TicketRewriteDraft.restore(receipt.ticketId(), Optional.empty(), history), see));
  }

  private record Fields(TicketPriority priority, String branchSuffix, EngineChoice design,
                        EngineChoice implementation, int links, int attempts, int uploads,
                        TicketType type, Maintenance maintenance, CardColor color, int references) {
  }
}
