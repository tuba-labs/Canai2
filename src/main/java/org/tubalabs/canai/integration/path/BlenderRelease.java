package org.tubalabs.canai.integration.path;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.Accessors;

/** Portable builds from https://download.blender.org/release/Blender5.2/blender-5.2.6.sha256. */
@RequiredArgsConstructor
@Accessors(fluent = true)
public enum BlenderRelease {
  WINDOWS_X64("windows-x64", 405737032,
      "005457c5228eb777adadc3587a8d8eef864cac730b92001f6cffd1918c1f033e"),
  WINDOWS_ARM64("windows-arm64", 274089715,
      "8f53dbbbbae93344e283a7e8e083cdcb25f17fead12dd4517810db0ea6de4c11"),
  LINUX_X64("linux-x64", 384196244,
      "cb46b4a3f2cb033e4a1813d024ca5b184bd8738194e5aca8e6d313cd8a4cde4e");

  public static final String VERSION = "5.2.6";
  private final String platform;
  @Getter
  private final long bytes;
  @Getter
  private final String sha256;

  public static Optional<BlenderRelease> current() {
    return select(System.getProperty("os.name"), System.getProperty("os.arch"));
  }

  static Optional<BlenderRelease> select(String system, String cpu) {
    final String arch = cpu.toLowerCase(Locale.ROOT);
    final boolean x64 = arch.equals("amd64") || arch.equals("x86_64");
    if (system.startsWith("Windows")) {
      if (x64) {
        return Optional.of(WINDOWS_X64);
      }
      if (arch.equals("arm64") || arch.equals("aarch64")) {
        return Optional.of(WINDOWS_ARM64);
      }
    }
    return system.equals("Linux") && x64 ? Optional.of(LINUX_X64) : Optional.empty();
  }

  public String url() {
    return "https://download.blender.org/release/Blender5.2/" + directory()
        + (this == LINUX_X64 ? ".tar.xz" : ".zip");
  }

  public String directory() {
    return "blender-" + VERSION + "-" + platform;
  }

  public Path launcher(Path home) {
    return home.resolve(directory()).resolve(this == LINUX_X64 ? "blender" : "blender.exe");
  }
}
