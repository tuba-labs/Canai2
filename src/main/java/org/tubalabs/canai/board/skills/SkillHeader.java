package org.tubalabs.canai.board.skills;

import com.fasterxml.jackson.core.io.JsonStringEncoder;
import java.io.StringReader;
import java.util.HashMap;
import java.util.Map;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.error.YAMLException;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.ScalarNode;

/** Compose without constructing YAML objects. Only replace the two owned scalar spans. */
record SkillHeader(String source, ScalarNode name, ScalarNode description) {
  private static final String INVALID =
      "Use YAML front matter with one plain or quoted name and a text description.";

  static SkillHeader parse(String source) {
    try {
      if (!(new Yaml().compose(new StringReader(source)) instanceof MappingNode mapping)) {
        throw new InvalidSkill(INVALID);
      }
      final Map<String, ScalarNode> fields = new HashMap<>();
      for (final NodeTuple entry : mapping.getValue()) {
        if (entry.getKeyNode() instanceof ScalarNode key
            && ("name".equals(key.getValue()) || "description".equals(key.getValue()))) {
          if (!(entry.getValueNode() instanceof ScalarNode value) || value.getAnchor() != null
              || fields.put(key.getValue(), value) != null) {
            throw new InvalidSkill(INVALID);
          }
        }
      }
      if (fields.size() != 2) {
        throw new InvalidSkill(INVALID);
      }
      return new SkillHeader(source, fields.get("name"), fields.get("description"));
    } catch (final YAMLException e) {
      throw new InvalidSkill(INVALID, e);
    }
  }

  String edit(SkillDbo skill) {
    final StringBuilder updated = new StringBuilder(source);
    if (name.getStartMark().getIndex() < description.getStartMark().getIndex()) {
      replace(updated, description, skill.description());
      replace(updated, name, skill.name());
    } else {
      replace(updated, name, skill.name());
      replace(updated, description, skill.description());
    }
    return updated.toString();
  }

  private void replace(StringBuilder updated, ScalarNode node, String value) {
    if (node.getValue().equals(value)) {
      return;
    }
    // SnakeYAML marks count code points, while StringBuilder indexes UTF-16 code units.
    final int start = source.offsetByCodePoints(0, node.getStartMark().getIndex());
    int end = source.offsetByCodePoints(0, node.getEndMark().getIndex());
    while (end > start && "\r\n".indexOf(source.charAt(end - 1)) >= 0) {
      end--;
    }
    updated.replace(start, end, quote(value));
  }

  static String quote(String value) {
    return "\"" + new String(JsonStringEncoder.getInstance().quoteAsString(value)) + "\"";
  }
}
