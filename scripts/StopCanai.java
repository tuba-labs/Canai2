import com.sun.tools.attach.VirtualMachine;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import javax.management.MBeanServerConnection;
import javax.management.ObjectName;
import javax.management.ReflectionException;
import javax.management.remote.JMXConnector;
import javax.management.remote.JMXConnectorFactory;
import javax.management.remote.JMXServiceURL;

/** Keep a local JMX connection warm for the PowerShell controller's handover. */
class StopCanai {
  public static void main(String[] args) throws Exception {
    final VirtualMachine vm = VirtualMachine.attach(args[0]);
    final String address;
    try {
      address = vm.startLocalManagementAgent();
    } finally {
      vm.detach();
    }
    final ObjectName admin =
        new ObjectName("org.springframework.boot:type=Admin,name=SpringApplication");
    try (final JMXConnector connection = JMXConnectorFactory.connect(new JMXServiceURL(address))) {
      final MBeanServerConnection server = connection.getMBeanServerConnection();
      if (args.length == 2 && args[1].startsWith("agent-")) {
        final ObjectName agent = new ObjectName("org.tubalabs.canai:type=AgentV1");
        final long limit = System.nanoTime() + 60_000_000_000L;
        while (!server.isRegistered(agent) && System.nanoTime() < limit) {
          Thread.sleep(100);
        }
        if (!server.isRegistered(agent)) {
          throw new IllegalStateException("Incompatible agent service.");
        }
        if ("agent-check".equals(args[1])) {
          try {
            if (Boolean.TRUE.equals(server.invoke(agent, "forwardsBoardTools", null, null))
                && Boolean.TRUE.equals(server.invoke(agent, "executionRequests", null, null))
                && Boolean.TRUE.equals(server.invoke(agent, "interactiveMcp", null, null))
                && Boolean.TRUE.equals(server.invoke(agent, "commandApprovals", null, null))) {
              return;
            }
          } catch (ReflectionException missing) {
            if (!(missing.getCause() instanceof NoSuchMethodException)) {
              throw missing;
            }
          }
          System.out.println("Agent outdated. Use Upgrade agent in App settings.");
          System.exit(3);
        }
        if ("agent-stop".equals(args[1])) {
          try {
            server.invoke(agent, "drain", null, null);
          } catch (IOException disconnected) {
            // Launcher checks actual process exit.
          }
        }
        return;
      }
      final ObjectName work = new ObjectName("org.tubalabs.canai:type=WorkDrain");
      if (!server.isRegistered(admin)) {
        throw new IllegalStateException("The Canai launcher shutdown control is unavailable.");
      }
      if (args.length == 2 && args[1].equals("control")) {
        control(server, admin);
        return;
      }
      if (!server.isRegistered(work)) {
        throw new IllegalStateException("This instance needs a one-time manual stop after its "
            + "active tickets and editor requests finish. Then start it with the updated launcher.");
      }
      System.out.println("Waiting for active ticket workers and editor requests to finish.");
      server.invoke(work, "drain", new Object[0], new String[0]);
      System.out.println("Active work finished. Shutting down Canai.");
      try {
        server.invoke(admin, "shutdown", new Object[0], new String[0]);
      } catch (IOException disconnected) {
        // Spring closes the connector during shutdown. The caller checks that the JVM exits.
      }
    }
  }

  private static void control(MBeanServerConnection server, ObjectName admin) throws Exception {
    final ObjectName deployment = new ObjectName("org.tubalabs.canai:type=Deployment");
    final ObjectName mcp = new ObjectName("org.tubalabs.canai:type=BoardMcp");
    final BufferedReader commands = new BufferedReader(
        new InputStreamReader(System.in, StandardCharsets.US_ASCII));
    for (String line; (line = commands.readLine()) != null;) {
      try {
        if (line.equals("shutdown")) {
          server.invoke(admin, "shutdown", null, null);
          return;
        }
        final Object result = switch (line.split(" ", 2)[0]) {
          case "export" -> server.invoke(mcp, "exportCredentials", null, null);
          case "import" -> server.invoke(mcp, "importCredentials",
              new Object[] {line.substring(7)}, new String[] {String.class.getName()});
          default -> server.invoke(deployment, line, null, null);
        };
        System.out.println(result == null ? "OK" : "OK " + result);
      } catch (Exception failure) {
        if (line.equals("shutdown") && failure instanceof IOException) {
          return;
        }
        failure.printStackTrace(System.err);
        System.out.println("FAILED");
      }
    }
  }
}
