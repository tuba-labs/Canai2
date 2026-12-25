package org.tubalabs.canai.app.agent;

/** Versioned wire contract. Only strings and primitives cross the local JMX boundary. */
public interface AgentServiceMBean {
  String NAME = "org.tubalabs.canai:type=AgentV1";

  String runtime();

  boolean testingTools();

  boolean forwardsBoardTools();

  boolean repositoryForks();

  default int repositoryBytes(String run) {
    return -1;
  }

  void bind(String owner, long pid, int capacity);

  void unbind(String owner);

  String submit(String owner, String request);

  String inspect(String run);

  String steer(String owner, String run, String post);

  String outstanding();

  void cancel(String owner, String run);

  void acknowledge(String owner, String run);

  String resources(String owner, String action, String argument);

  void confirmStopped(String run, String board, String ticket);

  void drain();
}
