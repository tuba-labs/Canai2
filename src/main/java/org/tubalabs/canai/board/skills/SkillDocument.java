package org.tubalabs.canai.board.skills;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

record SkillDocument(String opening, SkillHeader header, String closing, String body) {
  private static final Pattern DELIMITER = Pattern.compile("(?m)^---[ \\t]*\\r?\\n");

  static SkillDocument parse(String text) {
    final Matcher delimiter = DELIMITER.matcher(text);
    if (!delimiter.find() || delimiter.start() != 0) {
      throw new InvalidSkill("Start SKILL.md with YAML front matter between --- lines.");
    }
    final int start = delimiter.end();
    if (!delimiter.find()) {
      throw new InvalidSkill("Close the YAML front matter with a --- line.");
    }
    return new SkillDocument(text.substring(0, start),
        SkillHeader.parse(text.substring(start, delimiter.start())),
        delimiter.group(), text.substring(delimiter.end()));
  }

  SkillDbo skill() {
    return new SkillDbo(header.name().getValue(), header.description().getValue(),
        body.replace("\r\n", "\n"));
  }

  String edit(SkillDbo draft) {
    final String markdown = skill().instructions().equals(draft.instructions()) ? body
        : draft.instructions().replace("\n", opening.endsWith("\r\n") ? "\r\n" : "\n");
    return opening + header.edit(draft) + closing + markdown;
  }

  static String create(SkillDbo draft) {
    return "---\nname: " + SkillHeader.quote(draft.name())
        + "\ndescription: " + SkillHeader.quote(draft.description())
        + "\n---\n" + draft.instructions();
  }
}
