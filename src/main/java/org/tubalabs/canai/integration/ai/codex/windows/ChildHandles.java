package org.tubalabs.canai.integration.ai.codex.windows;

import static org.tubalabs.canai.integration.ai.codex.windows.JobApi.check;

import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.WinBase;
import com.sun.jna.platform.win32.WinBase.SECURITY_ATTRIBUTES;
import com.sun.jna.platform.win32.WinBase.STARTUPINFO;
import com.sun.jna.platform.win32.WinNT;
import com.sun.jna.platform.win32.WinNT.HANDLE;
import com.sun.jna.platform.win32.WinNT.HANDLEByReference;
import java.io.File;
import java.io.IOException;
import java.lang.ProcessBuilder.Redirect;
import java.util.ArrayList;
import java.util.List;

/** Own all handles until launch succeeds, then transfer only the parent pipe ends. */
final class ChildHandles implements AutoCloseable {
  private final List<HANDLE> handles = new ArrayList<>();
  private final SECURITY_ATTRIBUTES inheritable = new SECURITY_ATTRIBUTES();
  private HANDLE reader;
  private HANDLE writer;

  void prepare(STARTUPINFO info, ProcessBuilder command) throws IOException {
    inheritable.bInheritHandle = true;
    info.dwFlags = WinBase.STARTF_USESTDHANDLES;
    final Redirect input = command.redirectInput();
    if (input == Redirect.PIPE) {
      info.hStdInput = pipe(true);
    } else {
      info.hStdInput = file(input.file(), WinNT.GENERIC_READ, WinNT.OPEN_EXISTING);
    }
    info.hStdOutput = pipe(false);
    final Redirect error = command.redirectError();
    info.hStdError = error == Redirect.DISCARD
        ? file(new File("NUL"), WinNT.GENERIC_WRITE, WinNT.OPEN_EXISTING)
        : file(error.file(), WinNT.GENERIC_WRITE, WinNT.CREATE_ALWAYS);
  }

  private HANDLE file(File file, int access, int disposition) throws IOException {
    final HANDLE handle = Kernel32.INSTANCE.CreateFile(file.getPath(), access,
        WinNT.FILE_SHARE_READ | WinNT.FILE_SHARE_WRITE | WinNT.FILE_SHARE_DELETE,
        inheritable, disposition, WinNT.FILE_ATTRIBUTE_NORMAL, null);
    check(!WinBase.INVALID_HANDLE_VALUE.equals(handle), "CreateFile");
    handles.add(handle);
    return handle;
  }

  private HANDLE pipe(boolean input) throws IOException {
    final HANDLEByReference read = new HANDLEByReference();
    final HANDLEByReference write = new HANDLEByReference();
    check(Kernel32.INSTANCE.CreatePipe(read, write, null, 0), "CreatePipe");
    handles.add(read.getValue());
    handles.add(write.getValue());
    final HANDLE child = input ? read.getValue() : write.getValue();
    check(Kernel32.INSTANCE.SetHandleInformation(child, WinBase.HANDLE_FLAG_INHERIT,
        WinBase.HANDLE_FLAG_INHERIT), "SetHandleInformation");
    if (input) {
      writer = write.getValue();
    } else {
      reader = read.getValue();
    }
    return child;
  }

  PipeReader reader() {
    return new PipeReader(reader);
  }

  PipeWriter writer() {
    return new PipeWriter(writer);
  }

  void transfer() {
    handles.remove(reader);
    handles.remove(writer);
  }

  @Override
  public void close() {
    handles.forEach(Kernel32.INSTANCE::CloseHandle);
  }
}
