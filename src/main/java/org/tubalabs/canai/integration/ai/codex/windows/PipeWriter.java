package org.tubalabs.canai.integration.ai.codex.windows;

import static org.tubalabs.canai.integration.ai.codex.windows.JobApi.check;

import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.WinNT.HANDLE;
import com.sun.jna.ptr.IntByReference;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.Objects;

final class PipeWriter extends OutputStream {
  private HANDLE handle;

  PipeWriter(HANDLE handle) {
    this.handle = handle;
  }

  @Override
  public void write(int value) throws IOException {
    write(new byte[] {(byte) value});
  }

  @Override
  public synchronized void write(byte[] bytes, int offset, int length) throws IOException {
    Objects.checkFromIndexSize(offset, length, bytes.length);
    if (handle == null) {
      throw new IOException("Codex input is closed.");
    }
    final IntByReference written = new IntByReference();
    final byte[] buffer = offset == 0 ? bytes : Arrays.copyOfRange(bytes, offset, offset + length);
    check(Kernel32.INSTANCE.WriteFile(handle, buffer, length, written, null), "WriteFile");
    if (written.getValue() != length) {
      throw new IOException("Incomplete write to Codex.");
    }
  }

  @Override
  public synchronized void close() {
    if (handle != null) {
      Kernel32.INSTANCE.CloseHandle(handle);
      handle = null;
    }
  }
}
