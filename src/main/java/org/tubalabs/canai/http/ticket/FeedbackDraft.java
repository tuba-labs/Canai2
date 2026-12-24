package org.tubalabs.canai.http.ticket;

import java.util.List;
import java.util.Map;
import org.springframework.web.multipart.MultipartFile;

/** Only the editable text and decision travel across the redirect, never request or file data. */
record FeedbackDraft(String target, long version, Map<String, String> fields, boolean reselect) {
  FeedbackDraft(String target, long version, Map<String, String> fields, List<MultipartFile> files) {
    this(target, version, fields, files != null && files.stream().anyMatch(file ->
        file.getOriginalFilename() != null && !file.getOriginalFilename().isEmpty()));
  }

  public boolean matches(String form, long currentVersion) {
    return target.equals(form) && version == currentVersion;
  }
}
