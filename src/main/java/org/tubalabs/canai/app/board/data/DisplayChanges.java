package org.tubalabs.canai.app.board.data;

/** Conflate publications while a consumer is rendering or sending its previous snapshot. */
public final class DisplayChanges {
  private long revision;

  synchronized void signal() {
    revision++;
    notifyAll();
  }

  public synchronized long revision() {
    return revision;
  }

  public synchronized void await(long seen) throws InterruptedException {
    if (revision == seen) {
      // Worker activity and cached overview inputs can change independently of ticket writes.
      wait(1000);
    }
  }
}
