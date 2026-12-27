package org.tubalabs.canai.app.agent;

/** Local JMX carries strings, primitives and media bytes. */
public interface AgentServiceMBean {
  String NAME = "org.tubalabs.canai:type=AgentV1";

  String runtime();

  boolean executionRequests();

  boolean testingTools();

  boolean forwardsBoardTools();

  boolean repositoryForks();

  default int repositoryBytes(String run) {
    return -1;
  }

  void bind(String owner, long pid, int capacity);

  void unbind(String owner);

  String submit(String owner, String request);

  String openCall(String owner, String request, String endpoint, String credential);

  String resumeCall(String owner, String run, String endpoint, String credential);

  String pendingCalls(String owner);

  void detachCall(String owner, String run);

  String events(String owner, String run, int offset);

  boolean interactiveMcp();

  /** Older launchers probe this operation before they start the replacement application. */
  boolean commandApprovals();

  // Retain the original decision operation across application handovers.
  boolean decideMcp(String owner, String run, String request, boolean allow);

  byte[] media(String owner, String run, int index);

  String warm(String owner, String harness, String engine, String map);

  String quota(String harness);

  String inspect(String run);

  String steer(String owner, String run, String post);

  String outstanding();

  void cancel(String owner, String run);

  void acknowledge(String owner, String run);

  String resources(String owner, String action, String argument);

  void confirmStopped(String run, String board, String ticket);

  void drain();
}
