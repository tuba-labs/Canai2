package org.tubalabs.canai.board.ticket.persistence.files;

import java.io.IOException;

@FunctionalInterface
public interface IoSupplier<T> {
  T get() throws IOException;
}
