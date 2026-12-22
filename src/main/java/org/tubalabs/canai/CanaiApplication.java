package org.tubalabs.canai;

import java.util.Arrays;
import java.util.Optional;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.tubalabs.canai.app.agent.AgentProcess;
import org.tubalabs.canai.integration.notification.matrix.trixnity.MatrixEncryption;

@SpringBootApplication
public class CanaiApplication {

  public static void main(String[] args) throws Exception {
    final boolean agent = Arrays.asList(args).contains("--agent-service");
    if (agent || Arrays.stream(args).anyMatch(arg -> arg.startsWith("--canai.agent.pid="))) {
      // The local Attach connector otherwise advertises the current LAN adapter to its peer.
      System.getProperties().putIfAbsent("java.rmi.server.hostname", "127.0.0.1");
    }
    if (agent) {
      AgentProcess.run();
      return;
    }
    if (Arrays.asList(args).contains("--check-matrix-encryption")) {
      final Optional<String> problem = new MatrixEncryption().check();
      if (problem.isPresent()) {
        System.err.println(problem.get());
        System.exit(1);
      } else {
        System.out.println("Matrix encryption ready. Vodozemac Megolm round trip passed.");
      }
      return;
    }
    SpringApplication.run(CanaiApplication.class, args);
  }
}
