package org.tubalabs.canai.app.ticket.execution;

import java.lang.management.ManagementFactory;
import java.util.concurrent.CountDownLatch;
import javax.management.ObjectName;
import javax.management.StandardMBean;
import org.tubalabs.canai.app.agent.AgentServiceMBean;

/** The original wire interface deliberately has no testingTools operation. */
final class LegacyAgentFixture {
  public interface Legacy {
    String runtime();

    void bind(String owner, long pid, int capacity);

    void unbind(String owner);

    void drain();
  }

  static void serve() throws Exception {
    final CountDownLatch stop = new CountDownLatch(1);
    final Legacy service = new Legacy() {
      @Override
      public String runtime() {
        return System.getenv("CANAI_RUNTIME_DIR");
      }

      @Override
      public void bind(String owner, long pid, int capacity) {
      }

      @Override
      public void unbind(String owner) {
      }

      @Override
      public void drain() {
        stop.countDown();
      }
    };
    ManagementFactory.getPlatformMBeanServer().registerMBean(
        new StandardMBean(service, Legacy.class), new ObjectName(AgentServiceMBean.NAME));
    stop.await();
  }
}
