package org.tubalabs.canai.tools;

import static org.mockito.Mockito.mock;

/** Use doReturn/doAnswer for supported operations. Mockito retains the arguments for verify. */
public final class StrictDouble {
  private StrictDouble() {
  }

  public static <T> T strict(Class<T> type) {
    return mock(type, call -> {
      throw new AssertionError("Unexpected " + type.getSimpleName() + "."
          + call.getMethod().getName());
    });
  }
}
