package org.tubalabs.canai.app.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.lang.management.ManagementFactory;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.CountDownLatch;
import javax.management.MBeanServer;
import javax.management.ObjectName;
import javax.management.StandardMBean;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.tubalabs.canai.app.ai.ResourceLeaseManager;
import org.tubalabs.canai.app.board.data.BoardMcpAccess;
import org.tubalabs.canai.app.board.registration.BoardLookup;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.CodexSettingsStore;
import org.tubalabs.canai.app.settings.YamlSettingsStore;
import org.tubalabs.canai.http.mcp.AgentBoardRoute;
import org.tubalabs.canai.http.mcp.AgentMcpListener;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.codex.CodexHarness;
import org.tubalabs.canai.tools.RepositoryYaml;

/** Separate entry point. No board engine, ownership listeners, Git or application HTTP routes. */
public final class AgentProcess {
  private AgentProcess() {
  }

  public static void run() throws Exception {
    try (final AnnotationConfigApplicationContext context =
        new AnnotationConfigApplicationContext()) {
      context.registerBean(ObjectMapper.class, () -> new ObjectMapper().findAndRegisterModules());
      context.registerBean(YamlSettingsStore.class,
          () -> new YamlSettingsStore(RepositoryYaml.builder().build()));
      context.register(CanaiRuntimeDirectory.class, CodexSettingsStore.class, HarnessRegistry.class);
      context.scan(CodexHarness.class.getPackageName());
      context.refresh();
      serve(context.getBean(CanaiRuntimeDirectory.class), context.getBean(HarnessRegistry.class));
    }
  }

  public static void serve(CanaiRuntimeDirectory runtime, HarnessRegistry harnesses) throws Exception {
    final Path directory = Files.createDirectories(runtime.path().resolve("agent"));
    final ResourceLeaseManager leases = ResourceLeaseManager.service();
    final BoardMcpAccess access = new BoardMcpAccess(BoardLookup.registrations(runtime), leases,
        new RestartAdmission());
    try (final FileChannel lock = FileChannel.open(directory.resolve("service.lock"),
        StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        final FileLock held = lock.tryLock();
        final AgentBoardRoute route = new AgentBoardRoute();
        final AgentMcpListener listener = new AgentMcpListener(access, route, runtime)) {
      if (held == null) {
        throw new IllegalStateException("Another agent service owns this runtime.");
      }
      final CountDownLatch stopped = new CountDownLatch(1);
      final AgentRuns runs = new AgentRuns(harnesses,
          new RunStore(Files.createDirectories(directory.resolve("runs"))), listener::connect);
      final AgentService service = new AgentService(runtime.path(), runs,
          new AgentResources(leases), route, stopped);
      final MBeanServer server = ManagementFactory.getPlatformMBeanServer();
      final ObjectName name = new ObjectName(AgentServiceMBean.NAME);
      server.registerMBean(new StandardMBean(service, AgentServiceMBean.class), name);
      try {
        stopped.await();
      } finally {
        server.unregisterMBean(name);
      }
    }
  }
}
