package org.tubalabs.canai.tools;

import java.nio.file.Path;

public final class CanaiDirectory {
  public static final String NAME = ".canai";

  private CanaiDirectory() {
  }

  public static Path ticketLogs(Path board) {
    return board.resolveSibling("." + board.getFileName() + "-logs");
  }

  public static Path privateTicketsRoot(Path board) {
    return board.resolveSibling("." + board.getFileName() + "-yolo");
  }
}
