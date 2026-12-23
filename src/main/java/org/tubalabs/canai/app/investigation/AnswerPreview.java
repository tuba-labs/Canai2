package org.tubalabs.canai.app.investigation;

/** Preview the ordinary answer while it streams. */
final class AnswerPreview {
  private enum State {
    OBJECT, KEY, KEY_TEXT, COLON, VALUE, TEXT, END, EXTRA, TAIL, DONE, INVALID
  }

  private final StringBuilder extraKey = new StringBuilder();
  private State state = State.OBJECT;
  private final StringBuilder text = new StringBuilder();
  private boolean escaped;
  private int digits;
  private int hex;
  private char high;

  String answer() {
    return length() == 0 ? "" : text.toString();
  }

  private int length() {
    return switch (state) {
      case TEXT, END, EXTRA, TAIL, DONE -> text.length();
      default -> 0;
    };
  }

  boolean append(String delta) {
    final int before = length();
    for (int i = 0; i < delta.length() && state != State.INVALID && state != State.TAIL; i++) {
      final char ch = delta.charAt(i);
      if (state == State.EXTRA) {
        if (extraKey.isEmpty() && Character.isWhitespace(ch)) {
          continue;
        }
        final String key = extraKey.append(ch).toString();
        if (key.equals("\"categoryChange\"") || key.equals("\"files\"")) {
          state = State.TAIL;
          break;
        }
        if (!"\"categoryChange\"".startsWith(key) && !"\"files\"".startsWith(key)) {
          state = State.INVALID;
        }
      } else if (state == State.KEY_TEXT || state == State.TEXT) {
        string(ch);
      } else if (" \t\r\n".indexOf(ch) < 0) {
        state = switch (state) {
          case OBJECT -> ch == '{' ? State.KEY : State.INVALID;
          case KEY -> ch == '"' ? State.KEY_TEXT : State.INVALID;
          case COLON -> ch == ':' ? State.VALUE : State.INVALID;
          case VALUE -> ch == '"' ? State.TEXT : State.INVALID;
          case END -> ch == '}' ? State.DONE : ch == ',' ? State.EXTRA : State.INVALID;
          default -> State.INVALID;
        };
      }
    }
    return length() != before;
  }

  private void string(char ch) {
    if (digits > 0) {
      final int digit = Character.digit(ch, 16);
      if (ch > 127 || digit < 0) {
        state = State.INVALID;
        return;
      }
      hex = hex * 16 + digit;
      if (--digits == 0) {
        decoded((char) hex);
      }
    } else if (escaped) {
      escaped = false;
      if (ch == 'u') {
        digits = 4;
        hex = 0;
      } else {
        final int index = "\"\\/bfnrt".indexOf(ch);
        if (index < 0) {
          state = State.INVALID;
        } else {
          decoded("\"\\/\b\f\n\r\t".charAt(index));
        }
      }
    } else if (ch == '\\') {
      escaped = true;
    } else if (ch < ' ' || ch == '"' && high != 0) {
      state = State.INVALID;
    } else if (ch != '"') {
      decoded(ch);
    } else if (state == State.KEY_TEXT) {
      state = "answer".contentEquals(text) ? State.COLON : State.INVALID;
      text.setLength(0);
    } else {
      state = State.END;
    }
  }

  private void decoded(char ch) {
    if ((high != 0) != Character.isLowSurrogate(ch)) {
      state = State.INVALID;
    } else if (high != 0) {
      text.append(high).append(ch);
      high = 0;
    } else if (Character.isHighSurrogate(ch)) {
      high = ch;
    } else {
      text.append(ch);
    }
  }
}
