package org.tubalabs.canai.app.ticket.edit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.investigation.DraftRequirements;
import org.tubalabs.canai.board.ticket.template.TicketTemplate;
import org.tubalabs.canai.board.ticket.template.TicketTemplateDbo;

class EditBriefTest {
  private final String reference = "${attachment:" + UUID.randomUUID() + "}";
  private final TicketTemplate template = new TicketTemplate(TicketTemplateDbo.builder()
      .name("Template").description("Keep exclusions.").goals(1).build(), List.of("Required"),
      List.of());
  private final EditBrief brief = new EditBrief("", List.of(new DraftText(2, "Pinned",
      "Read " + reference, List.of("Required", "Export", "Also export"))),
      List.of(new DraftRequirements(template)), true, Set.of(2));
  private final String edit = """
      [{"number":2,"title":"Pinned","text":"See %s","goals":["Export"]}]
      """.formatted(reference);

  @Test
  void keepsRequiredGoalsAndTemplateTextWhileDroppingRedundancy() throws IOException {
    final DraftText revised = brief.drafts(edit).getFirst();
    assertThat(revised.text()).contains(reference, "Keep exclusions.");
    assertThat(revised.goals()).containsExactly("Required", "Export");
  }

  @Test
  void rejectsWrongIdentityLostFilesAndInvalidContracts() {
    for (final String invalid : List.of(edit.replace(reference, "file"), edit.replace("2,", "1,"),
        edit.replace("Pinned", "Different"), edit.replace("\"Export\"", "42"), edit + "[]",
        "[]", edit.replace("\"title\"", "\"unknown\""))) {
      assertThatThrownBy(() -> brief.drafts(invalid)).isInstanceOfAny(IOException.class,
          IllegalArgumentException.class);
    }
    assertThatThrownBy(() -> EditBrief.Verdict.parse("""
        {"accepted":false,"objections":"","keep":""}
        """)).isInstanceOf(IllegalArgumentException.class);
  }
}
