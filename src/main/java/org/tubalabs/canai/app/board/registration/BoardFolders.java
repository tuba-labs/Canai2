package org.tubalabs.canai.app.board.registration;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

final class BoardFolders {
  static final String ROOT = "boards";
  private static final String CHECKOUT = "checkout";
  private static final int MAX_NAME_LENGTH = 64;
  private static final Pattern NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_-]{0,63}");
  private static final Pattern RESERVED =
      Pattern.compile("(?i:con|prn|aux|nul|com[1-9]|lpt[1-9])");

  private BoardFolders() {
  }

  static String idFromName(String name) {
    final String slug = Normalizer.normalize(name, Normalizer.Form.NFKD).toLowerCase(Locale.ROOT)
        .replaceAll("\\p{M}+", "").replaceAll("[^a-z0-9]+", "-").replaceFirst("^-", "");
    final String id = slug.substring(0, Math.min(slug.length(), MAX_NAME_LENGTH))
        .replaceFirst("-$", "");
    if (id.isEmpty()) {
      return "board";
    }
    return validName(id) ? id : "board-" + id;
  }

  static boolean validName(String folder) {
    return NAME.matcher(folder).matches() && !RESERVED.matcher(folder).matches();
  }

  static boolean validCheckoutPath(String id, String path) {
    final String prefix = checkoutPrefix(id);
    return path.startsWith(prefix) && validName(path.substring(prefix.length()));
  }

  static String checkoutPath(BoardBaseDbo board) {
    final String path = board.localFolder();
    return path != null && validCheckoutPath(board.id(), path)
        ? path : defaultCheckoutPath(board.id());
  }

  static String checkoutName(BoardBaseDbo board) {
    return checkoutPath(board).substring(checkoutPrefix(board.id()).length());
  }

  static String boardName(BoardBaseDbo board) {
    return "board".equalsIgnoreCase(checkoutName(board)) ? "board-data" : "board";
  }

  static String defaultCheckoutPath(String id) {
    return checkoutPrefix(id) + CHECKOUT;
  }

  private static String checkoutPrefix(String id) {
    return ROOT + "/" + id + "/";
  }
}
