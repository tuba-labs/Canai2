package org.tubalabs.canai.app.deployment;

import java.nio.file.Path;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.support.AbstractBeanDefinition;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.tubalabs.canai.app.settings.BoardSettingsManager;

/** Let the launcher fixture advance one scheduled minute after both commits are visible. */
public record DeploymentTick(Path signal)
    implements ApplicationContextInitializer<ConfigurableApplicationContext> {
  @Override
  public void initialize(ConfigurableApplicationContext context) {
    context.addBeanFactoryPostProcessor(factory -> {
      final String name = factory.getBeanNamesForType(DeploymentSchedule.class, false, false)[0];
      final AbstractBeanDefinition bean = (AbstractBeanDefinition) factory.getBeanDefinition(name);
      bean.setInstanceSupplier(() -> new DeploymentSchedule(
          factory.getBean(DeploymentLauncher.class), factory.getBean(BoardSettingsManager.class),
          factory.getBean(TestDeployment.class), new Timer()));
    });
  }

  private final class Timer extends ScheduledThreadPoolExecutor {
    private Timer() {
      super(1, Thread.ofPlatform().daemon().factory());
    }

    @Override
    public ScheduledFuture<?> scheduleWithFixedDelay(Runnable task, long first, long delay,
        TimeUnit unit) {
      if (first != 1 || delay != 1 || unit != TimeUnit.MINUTES) {
        throw new IllegalArgumentException("Expected the saved one-minute schedule");
      }
      return super.scheduleWithFixedDelay(() -> {
        if (signal.toFile().delete()) {
          task.run();
        }
      }, 0, 100, TimeUnit.MILLISECONDS);
    }
  }
}
