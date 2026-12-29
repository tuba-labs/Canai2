package org.tubalabs.canai.integration.ai.codex.windows;

import static org.tubalabs.canai.integration.ai.codex.windows.JobApi.check;

import com.sun.jna.Native;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.WinError;
import com.sun.jna.platform.win32.WinNT.HANDLE;
import com.sun.jna.ptr.IntByReference;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.util.Objects;
import lombok.RequiredArgsConstructor;

/** Never block a virtual thread in ReadFile or wait for a grandchild to release stdout. */
@RequiredArgsConstructor
final class PipeReader extends InputStream {
  private final HANDLE handle;
  private final IntByReference count = new IntByReference();
  private InputStream tail;

  @Override
  public int read() throws IOException {
    final byte[] one = new byte[1];
    return read(one) < 0 ? -1 : Byte.toUnsignedInt(one[0]);
  }

  @Override
  public int read(byte[] bytes, int offset, int size) throws IOException {
    Objects.checkFromIndexSize(offset, size, bytes.length);
    while (true) {
      synchronized (this) {
        if (tail != null) {
          return tail.read(bytes, offset, size);
        }
        final int available = availableBytes();
        if (available < 0 || size == 0) {
          return size == 0 ? 0 : -1;
        }
        if (available > 0) {
          final int length = Math.min(available, size);
          final byte[] buffer = offset == 0 ? bytes : new byte[length];
          final int read = receive(buffer, length);
          if (offset != 0) {
            System.arraycopy(buffer, 0, bytes, offset, read);
          }
          return read;
        }
      }
      try {
        Thread.sleep(15);
      } catch (final InterruptedException interrupted) {
        Thread.currentThread().interrupt();
        throw new InterruptedIOException("Interrupted reading Codex output");
      }
    }
  }

  private int availableBytes() throws IOException {
    if (!Kernel32.INSTANCE.PeekNamedPipe(handle, null, 0, null, count, null)) {
      if (Native.getLastError() == WinError.ERROR_BROKEN_PIPE) {
        return -1;
      }
      check(false, "PeekNamedPipe");
    }
    return count.getValue();
  }

  private int receive(byte[] bytes, int length) throws IOException {
    check(Kernel32.INSTANCE.ReadFile(handle, bytes, length, count, null), "ReadFile");
    return count.getValue();
  }

  synchronized void finish() throws IOException {
    if (tail == null) {
      try {
        final int length = availableBytes();
        if (length > 0) {
          final byte[] bytes = new byte[length];
          tail = new ByteArrayInputStream(bytes, 0, receive(bytes, length));
        }
      } finally {
        if (tail == null) {
          tail = InputStream.nullInputStream();
        }
        Kernel32.INSTANCE.CloseHandle(handle);
      }
    }
  }

  @Override
  public synchronized void close() {
    if (tail == null) {
      tail = InputStream.nullInputStream();
      Kernel32.INSTANCE.CloseHandle(handle);
    }
  }
}
