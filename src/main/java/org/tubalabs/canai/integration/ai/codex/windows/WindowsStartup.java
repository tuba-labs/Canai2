package org.tubalabs.canai.integration.ai.codex.windows;

import static org.tubalabs.canai.integration.ai.codex.windows.JobApi.API;
import static org.tubalabs.canai.integration.ai.codex.windows.JobApi.check;

import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure.FieldOrder;
import com.sun.jna.platform.win32.BaseTSD.SIZE_T;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.WinBase.PROCESS_INFORMATION;
import com.sun.jna.platform.win32.WinBase.STARTUPINFO;
import com.sun.jna.platform.win32.WinDef.DWORD;
import com.sun.jna.platform.win32.WinNT.HANDLE;
import java.io.IOException;

/** STARTUPINFOEX assigns the job atomically and restricts inheritance to this child's stdio. */
@FieldOrder("attributes")
public final class WindowsStartup extends STARTUPINFO {
  private static final int PROC_THREAD_ATTRIBUTE_HANDLE_LIST = 0x20002;
  private static final int PROC_THREAD_ATTRIBUTE_JOB_LIST = 0x2000d;
  private static final int EXTENDED_STARTUPINFO_PRESENT = 0x80000;
  private static final int CREATE_UNICODE_ENVIRONMENT = 0x400;
  private static final int CREATE_NO_WINDOW = 0x8000000;
  private static final int CREATE_SUSPENDED = 4;
  public Pointer attributes;

  PROCESS_INFORMATION launch(WindowsJob job, ProcessBuilder command) throws IOException {
    try (final Memory size = new Memory(Native.SIZE_T_SIZE);
         final Memory jobs = handles(job.handle());
         final Memory streams = handles(hStdInput, hStdOutput, hStdError);
         final Memory environment = WindowsCommand.environment(command.environment())) {
      size.clear();
      API.initializeProcThreadAttributeList(null, 2, 0, size);
      final long bytes = Native.SIZE_T_SIZE == 8 ? size.getLong(0) : size.getInt(0);
      check(bytes > 0, "Size process attributes");
      try (final Memory list = new Memory(bytes)) {
        check(API.initializeProcThreadAttributeList(list, 2, 0, size),
            "InitializeProcThreadAttributeList");
        try {
          attributes = list;
          attribute(PROC_THREAD_ATTRIBUTE_JOB_LIST, jobs);
          attribute(PROC_THREAD_ATTRIBUTE_HANDLE_LIST, streams);
          return create(command, environment);
        } finally {
          API.deleteProcThreadAttributeList(list);
        }
      }
    }
  }

  private PROCESS_INFORMATION create(ProcessBuilder command, Memory environment)
      throws IOException {
    final PROCESS_INFORMATION process = new PROCESS_INFORMATION();
    final DWORD flags = new DWORD(EXTENDED_STARTUPINFO_PRESENT | CREATE_UNICODE_ENVIRONMENT
        | CREATE_NO_WINDOW | CREATE_SUSPENDED);
    final String cwd = command.directory() == null ? null : command.directory().getAbsolutePath();
    check(Kernel32.INSTANCE.CreateProcessW(command.command().getFirst(),
        WindowsCommand.line(command.command()), null, null, true, flags, environment,
        cwd, this, process), "CreateProcessW in Codex job");
    return process;
  }

  private static Memory handles(HANDLE... handles) {
    final Memory data = new Memory((long) handles.length * Native.POINTER_SIZE);
    for (int i = 0; i < handles.length; i++) {
      data.setPointer((long) i * Native.POINTER_SIZE, handles[i].getPointer());
    }
    return data;
  }

  private void attribute(int key, Memory value) throws IOException {
    check(API.updateProcThreadAttribute(attributes, 0, new SIZE_T(key), value,
        new SIZE_T(value.size()), null, null), "UpdateProcThreadAttribute");
  }
}
