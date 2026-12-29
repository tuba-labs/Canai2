package org.tubalabs.canai.integration.ai.codex.windows;

import com.sun.jna.FunctionMapper;
import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.BaseTSD.SIZE_T;
import com.sun.jna.platform.win32.WinNT.HANDLE;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.win32.StdCallLibrary;
import java.io.IOException;
import java.util.Map;

/** Kernel32 entry points missing from JNA's platform mapping. */
interface JobApi extends StdCallLibrary {
  FunctionMapper NAMES = (library, method) -> Character.toUpperCase(method.getName().charAt(0))
      + method.getName().substring(1);
  JobApi API = Native.load("kernel32", JobApi.class, Map.of(Library.OPTION_FUNCTION_MAPPER, NAMES));

  HANDLE createJobObjectW(Pointer security, Pointer name);

  boolean setInformationJobObject(HANDLE job, int type, Pointer data, int size);

  boolean queryInformationJobObject(HANDLE job, int type, Pointer data, int size, Pointer returned);

  boolean isProcessInJob(HANDLE process, HANDLE job, IntByReference result);

  boolean initializeProcThreadAttributeList(Pointer list, int count, int flags, Pointer size);

  boolean updateProcThreadAttribute(Pointer list, int flags, SIZE_T key, Pointer value,
      SIZE_T size, Pointer previous, Pointer returned);

  void deleteProcThreadAttributeList(Pointer list);

  int resumeThread(HANDLE thread);

  static void check(boolean success, String operation) throws IOException {
    if (!success) {
      throw new IOException(operation + " failed with Windows error " + Native.getLastError());
    }
  }
}
