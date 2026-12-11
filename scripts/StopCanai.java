import com.sun.tools.attach.VirtualMachine;
import java.io.IOException;
import javax.management.MBeanServerConnection;
import javax.management.ObjectName;
import javax.management.remote.JMXConnector;
import javax.management.remote.JMXConnectorFactory;
import javax.management.remote.JMXServiceURL;

/** Waits for work to finish before requesting shutdown of the launcher-managed JVM. */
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
      final ObjectName work = new ObjectName("org.tubalabs.canai:type=WorkDrain");
      if (!server.isRegistered(admin)) {
        throw new IllegalStateException("The Canai launcher shutdown control is unavailable.");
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
}
