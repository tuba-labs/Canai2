package org.tubalabs.canai.app.board.activity;

import java.time.Instant;

record BoardActivityDbo(String board, Instant lastWrite, Instant disconnected, boolean paused) {
}
