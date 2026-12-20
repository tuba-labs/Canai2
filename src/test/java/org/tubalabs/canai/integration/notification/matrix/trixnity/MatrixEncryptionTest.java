package org.tubalabs.canai.integration.notification.matrix.trixnity;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.springframework.core.OverridingClassLoader;

@EnabledOnOs({OS.WINDOWS, OS.LINUX})
@EnabledIfSystemProperty(named = "os.arch", matches = "amd64|x86_64|x64|x86-64")
class MatrixEncryptionTest {
  @Test
  void opensIndependentMegolmSessionsWithoutLogin() {
    final MatrixEncryption encryption = new MatrixEncryption();
    assertThat(encryption.check()).isEmpty();
    assertThat(encryption.check()).isEmpty();
  }

  @Test
  void unavailableNativeLibraryStaysLocalAndPrivateEvenAfterFailedInitialization()
      throws ReflectiveOperationException {
    // Give the JNI bindings fresh static initializers, regardless of test order.
    final MissingLibrary loader = new MissingLibrary();
    final Class<?> adapter = loader.loadClass(MatrixEncryption.class.getName());
    final Object encryption = adapter.getConstructor().newInstance();
    assertThat(loader.requested).isFalse();
    final Optional<?> first = (Optional<?>) adapter.getMethod("check").invoke(encryption);
    assertThat(loader.requested).isTrue();
    assertThat(first.orElseThrow().toString())
        .contains("Matrix encryption unavailable", "java.io.tmpdir")
        .doesNotContain("private-path", "UnsatisfiedLinkError");
    assertThat(adapter.getMethod("check").invoke(encryption)).isEqualTo(first);
  }

  private static final class MissingLibrary extends OverridingClassLoader {
    private boolean requested;

    MissingLibrary() {
      super(MatrixEncryption.class.getClassLoader());
    }

    @Override
    public InputStream getResourceAsStream(String name) {
      if (name.startsWith("natives/")) {
        requested = true;
        throw new UnsatisfiedLinkError("private-path");
      }
      return super.getResourceAsStream(name);
    }
  }
}
