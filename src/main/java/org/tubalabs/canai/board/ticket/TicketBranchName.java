package org.tubalabs.canai.board.ticket;

import java.util.regex.Pattern;

/** The fixed ticket prefix and editable suffix of a Git branch name. */
public final class TicketBranchName {
  public static final String NAMESPACE = "canai/";
  public static final int MAX_SUFFIX_LENGTH = 50;
  public static final Pattern SUFFIX = Pattern.compile("[a-z0-9_]*");
  private static final int MAX_STORED_SUFFIX_LENGTH = 233;

  private TicketBranchName() {
  }

  private static String prefix(TicketId id) {
    return base(id) + "_";
  }

  private static String base(TicketId id) {
    return NAMESPACE + id.value();
  }

  public static boolean validInput(String suffix) {
    return suffix.length() <= MAX_SUFFIX_LENGTH && SUFFIX.matcher(suffix).matches();
  }

  public static String fromSuffix(TicketId id, String suffix) {
    if (!validInput(suffix)) {
      throw new IllegalArgumentException("Invalid ticket branch suffix.");
    }
    return suffix.isEmpty() ? "" : prefix(id) + suffix;
  }

  static String validate(TicketId id, String name) {
    if (name == null || name.isEmpty()) {
      return "";
    }
    if (!hasStoredSuffix(id, name)) {
      throw new IllegalArgumentException("Invalid branch name for ticket " + id + ".");
    }
    return name;
  }

  public static String forTicket(TicketMetadata ticket) {
    return ticket.branchName().isEmpty() ? base(ticket.id()) : ticket.branchName();
  }

  public static boolean belongsTo(TicketMetadata ticket, String branch) {
    return branch.equals(forTicket(ticket)) || branch.equals(base(ticket.id()))
        || hasStoredSuffix(ticket.id(), branch);
  }

  private static boolean hasStoredSuffix(TicketId id, String name) {
    final String prefix = prefix(id);
    return name.startsWith(prefix) && name.length() > prefix.length()
        && name.length() <= prefix.length() + MAX_STORED_SUFFIX_LENGTH
        && SUFFIX.matcher(name.substring(prefix.length())).matches();
  }

  public static String suffix(TicketDbo ticket) {
    return suffix(ticket.id(), ticket.branchName());
  }

  public static String suffix(TicketMetadata ticket) {
    return suffix(ticket.id(), ticket.branchName());
  }

  private static String suffix(TicketId id, String name) {
    return name.isEmpty() ? "" : name.substring(prefix(id).length());
  }
}
