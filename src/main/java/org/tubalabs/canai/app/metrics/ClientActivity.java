package org.tubalabs.canai.app.metrics;

import lombok.Builder;

@Builder(toBuilder = true)
public record ClientActivity(String ip, long firstActive, long lastActive) {
}
