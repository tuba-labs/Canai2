package org.tubalabs.canai.tools;

import java.util.regex.Pattern;

/**
 * Rules shared by repository files that may be checked out on Windows or Unix.
 */
public final class PortableFilename {
  private static final Pattern ILLEGAL = Pattern.compile("[<>:\"/\\\\|?*\\p{Cc}\\p{Zl}\\p{Zp}]");
  private static final Pattern DEVICE = Pattern.compile(
      "(?i)(CON|PRN|AUX|NUL|CLOCK\\$|CONIN\\$|CONOUT\\$|(?:COM|LPT)[1-9¹²³])(?: *\\..*)?");
  private static final Pattern SHORT_NAME = Pattern.compile("[^.]{1,6}~[0-9]+(?:\\..*)?");

  private PortableFilename() {
  }

  public static boolean valid(String name) {
    return !name.isEmpty() && !name.startsWith(".") && !name.endsWith(".")
        && name.equals(name.strip()) && !ILLEGAL.matcher(name).find()
        && !DEVICE.matcher(name).matches() && !SHORT_NAME.matcher(name).matches();
  }

  public static String sanitize(String name) {
    final String clean = ILLEGAL.matcher(name).replaceAll("_").strip()
        .replaceFirst("[. ]+$", "");
    if (clean.isEmpty()) {
      return "attachment";
    }
    return valid(clean) ? clean : "_" + clean.replace('~', '_');
  }
}
