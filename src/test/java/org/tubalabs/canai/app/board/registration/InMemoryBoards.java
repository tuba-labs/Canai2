package org.tubalabs.canai.app.board.registration;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import com.google.common.jimfs.Configuration;
import com.google.common.jimfs.Jimfs;
import java.nio.file.FileSystem;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;

/** Keep board files in memory while run directories and host operations use native paths. */
@TestConfiguration(proxyBeanMethods = false)
public class InMemoryBoards {
  @Bean(destroyMethod = "close")
  public static FileSystem boardFiles() {
    return Jimfs.newFileSystem(Configuration.unix());
  }

  @Bean
  @Primary
  BoardBaseStore boardStore(FileSystem boardFiles, @Qualifier("yamlMapper") YAMLMapper yaml) {
    return new BoardBaseStore(runtime(boardFiles), yaml);
  }

  public static CanaiRuntimeDirectory runtime(FileSystem files) {
    final CanaiRuntimeDirectory runtime = mock(CanaiRuntimeDirectory.class);
    when(runtime.path()).thenReturn(files.getPath("/runtime"));
    return runtime;
  }
}
