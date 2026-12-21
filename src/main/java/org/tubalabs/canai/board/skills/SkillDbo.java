package org.tubalabs.canai.board.skills;

import lombok.Builder;

@Builder(toBuilder = true)
public record SkillDbo(String name, String description, String instructions) {
}
