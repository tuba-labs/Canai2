package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;

@FunctionalInterface
interface IoSupplier<T> {
  T get() throws IOException;
}
