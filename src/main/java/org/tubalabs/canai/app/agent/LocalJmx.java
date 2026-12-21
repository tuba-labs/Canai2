package org.tubalabs.canai.app.agent;

import com.sun.tools.attach.VirtualMachine;
import java.io.IOException;
import javax.management.JMX;
import javax.management.ObjectName;
import javax.management.remote.JMXConnector;
import javax.management.remote.JMXConnectorFactory;
import javax.management.remote.JMXServiceURL;

/** Same-account local Attach authentication. No remote management port or shared secret. */
public record LocalJmx<T>(JMXConnector connection, T api) implements AutoCloseable {
  public static <T> LocalJmx<T> open(long pid, String name, Class<T> api) throws IOException {
    try {
      final VirtualMachine machine = VirtualMachine.attach(Long.toString(pid));
      final String address;
      try {
        address = machine.startLocalManagementAgent();
      } finally {
        machine.detach();
      }
      final JMXConnector connection = JMXConnectorFactory.connect(new JMXServiceURL(address));
      try {
        return new LocalJmx<>(connection, JMX.newMBeanProxy(connection.getMBeanServerConnection(),
            new ObjectName(name), api));
      } catch (final Exception failure) {
        connection.close();
        throw failure;
      }
    } catch (final Exception failure) {
      throw new IOException("Could not attach to local service.", failure);
    }
  }

  @Override
  public void close() throws IOException {
    connection.close();
  }
}
