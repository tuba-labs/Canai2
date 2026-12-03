package org.tubalabs.canai.http.ticket;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.MediaType;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.board.ticket.testablegoal.TicketGoalEdit;
import org.tubalabs.canai.tools.MetadataText;

record TicketRegistrationChildren(List<TicketGoalEdit> goals, List<TicketAttachmentUpload> uploads,
                                  Set<UUID> retained) {
  private static final Pattern ATTACHMENT_REFERENCE = Pattern.compile(
      "\\$\\{attachment:([0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12})}");

  static TicketRegistrationChildren from(String[] goals, String[] goalIds,
      List<MultipartFile> files, String[] attachmentIds, String[] retained) {
    return new TicketRegistrationChildren(goals(goals, goalIds), uploads(files, attachmentIds),
        retained == null ? Set.of() : Set.copyOf(Arrays.stream(retained)
            .map(TicketFields::uuid).toList()));
  }

  static List<TicketGoalEdit> goals(String[] texts, String[] ids) {
    final List<TicketGoalEdit> result = new ArrayList<>();
    if (texts == null) {
      return result;
    }
    if (ids != null && ids.length != texts.length) {
      throw new IllegalArgumentException("Invalid testable goal IDs.");
    }
    for (int i = 0; i < texts.length; i++) {
      if (!texts[i].isBlank()) {
        final Optional<UUID> id = ids == null || ids[i].isEmpty() ? Optional.empty()
            : Optional.of(TicketFields.uuid(ids[i]));
        result.add(new TicketGoalEdit(id, texts[i]));
      }
    }
    return result;
  }

  private static List<TicketAttachmentUpload> uploads(List<MultipartFile> files, String[] ids) {
    final List<MultipartFile> named = files == null ? List.of() : files.stream()
        .filter(file -> StringUtils.hasLength(file.getOriginalFilename())).toList();
    if (ids != null && ids.length != named.size()) {
      throw new IllegalArgumentException("Select the attachments again before saving.");
    }
    final List<TicketAttachmentUpload> result = new ArrayList<>();
    final Set<UUID> used = new HashSet<>();
    for (int index = 0; index < named.size(); index++) {
      final MultipartFile file = named.get(index);
      final UUID id = ids == null ? UUID.randomUUID() : TicketFields.uuid(ids[index]);
      if (!used.add(id)) {
        throw new IllegalArgumentException("Each attachment must have a unique ID.");
      }
      result.add(new TicketAttachmentUpload(id, file.getOriginalFilename(),
          mimeType(file.getContentType()), file::getInputStream));
    }
    return List.copyOf(result);
  }

  boolean hasMissingReferences(String description) {
    final Set<String> uploaded = new HashSet<>();
    retained.forEach(id -> uploaded.add(id.toString()));
    uploads.forEach(upload -> uploaded.add(upload.id().toString()));
    return missingReference(description, uploaded)
        || goals.stream().anyMatch(goal -> missingReference(goal.text(), uploaded));
  }

  private static boolean missingReference(String text, Set<String> uploaded) {
    return ATTACHMENT_REFERENCE.matcher(text).results()
        .anyMatch(reference -> !uploaded.contains(reference.group(1)));
  }

  private static String mimeType(String value) {
    return StringUtils.hasText(value) && value.length() <= 255 && MetadataText.singleLine(value)
        ? value : MediaType.APPLICATION_OCTET_STREAM_VALUE;
  }
}
