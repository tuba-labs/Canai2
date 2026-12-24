package org.tubalabs.canai.app.codebase;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;

/** CBM admits one cache root per account. Don't queue agent reads behind a long index. */
@Component
@RequiredArgsConstructor
class CodebaseRuntime {
  private final CodebaseCli cli;
  private final LensSession lens;
  private final ReentrantLock nativeWork = new ReentrantLock(true);
  private volatile Indexing indexing;

  void index(BoardBaseDbo board, CodebaseProject project) throws IOException {
    acquire(30);
    try {
      indexing = new Indexing(board, Thread.currentThread());
      lens.stop();
      cli.index(project);
    } finally {
      indexing = null;
      nativeWork.unlock();
    }
  }

  void close(BoardBaseDbo board) {
    final Indexing worker = indexing;
    if (worker != null && worker.board.equals(board)) {
      worker.thread.interrupt();
    }
    lens.close(board);
  }

  JsonNode query(CodebaseProject project, GraphQuery query) throws IOException {
    acquire(1);
    try {
      lens.stop();
      return cli.query(project, query);
    } finally {
      nativeWork.unlock();
    }
  }

  JsonNode calls(CodebaseProject project) throws IOException {
    acquire(1);
    try {
      lens.stop();
      return cli.graph(project, "MATCH (a)-[:CALLS]->(b) RETURN a.file_path AS file, "
          + "a.name AS caller, b.name AS callee LIMIT 500");
    } finally {
      nativeWork.unlock();
    }
  }

  byte[] read(BoardBaseDbo board, CodebaseProject project, String route, byte[] body)
      throws IOException {
    acquire(20);
    try {
      return lens.read(board, project, route, body);
    } finally {
      nativeWork.unlock();
    }
  }

  private void acquire(int seconds) throws IOException {
    try {
      if (!nativeWork.tryLock(seconds, TimeUnit.SECONDS)) {
        throw new IOException("Codebase Memory is busy.");
      }
    } catch (final InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      throw new IOException("Codebase Memory interrupted.", interrupted);
    }
  }

  private record Indexing(BoardBaseDbo board, Thread thread) {
  }
}
