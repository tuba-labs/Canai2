package org.tubalabs.canai.board.hooks;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum TicketHook {
  BEGIN_DESIGN("Begin design"),
  END_DESIGN("End design"),
  BEGIN_IMPLEMENTATION("Begin implementation"),
  END_IMPLEMENTATION("End implementation"),
  BEGIN_CANCELLATION("Begin cancellation"),
  END_CANCELLATION("End cancellation"),
  BEGIN_MANUAL_TEST("Begin manual test"),
  VERIFY_REPAIR("Verify build repair"),
  BEGIN_RELEASE_CANDIDATE("Deploy release candidate for acceptance");

  private final String label;
}
