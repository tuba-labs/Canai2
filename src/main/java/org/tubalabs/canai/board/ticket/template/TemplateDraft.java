package org.tubalabs.canai.board.ticket.template;

import java.util.Map;

/** A proposal or a staged ticket carries only its own substitutions across editing and recovery. */
public interface TemplateDraft {
  Map<String, String> templateValues();
}
