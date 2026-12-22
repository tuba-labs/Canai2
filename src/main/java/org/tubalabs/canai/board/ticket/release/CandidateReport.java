package org.tubalabs.canai.board.ticket.release;

import org.tubalabs.canai.board.ticket.release.CandidateBoard.Card;
import org.tubalabs.canai.board.ticket.release.CandidateBoard.Check;
import org.tubalabs.canai.board.ticket.release.CandidateEventDbo.Kind;

public record CandidateReport(CandidateBoard board) {
  public boolean approved() {
    return board.decision().orElseThrow().kind() == Kind.APPROVE;
  }

  public String filename() {
    return approved() ? "canai_release_note_" + board.release().tagName().replace("%", "%25")
        .replace("/", "%2F") + ".md" : "rejected_rc_" + board.ticket().id() + ".md";
  }

  public String markdown() {
    final CandidateEventDbo decision = board.decision().orElseThrow();
    final StringBuilder text = new StringBuilder("# Release candidate ").append(board.ticket().id())
        .append(approved() ? " · Approved" : " · Rejected")
        .append("\n\n- Date: ").append(decision.at())
        .append("\n- Branch: ").append(board.release().targetBranch())
        .append("\n- Commit: ").append(decision.revision())
        .append("\n- Version: ").append(approved() ? board.release().tagName() : "Unreleased")
        .append("\n\n## Decision comment\n").append(block(decision.comment()))
        .append("\n## Summary\n\nTickets: ").append(board.cards().size())
        .append(" · Without goals: ").append(board.noGoals())
        .append("\n\nGoals: ").append(board.goals()).append(" · Passed: ").append(board.passed())
        .append(" · Failed: ").append(board.failed()).append(" · Incomplete: ")
        .append(board.outstanding()).append("\n\nWarnings: ")
        .append(board.warning().isEmpty() ? "None" : board.warning());
    for (final String column : board.columns()) {
      text.append("\n\n## ").append(column).append(" (").append(board.column(column).size())
          .append(")\n");
      for (final Card card : board.column(column)) {
        text.append("\n### ").append(card.id()).append(" · ").append(card.snapshot().title())
            .append("\n");
        for (final Check check : card.checks()) {
          text.append("\n#### ").append(check.key().map(Object::toString).orElse("Ticket verdict"))
              .append(" · ").append(check.result()).append("\n").append(block(check.text()));
          for (final CandidateEventDbo event : check.history()) {
            text.append("\n").append(event.at()).append(" · ").append(event.kind())
                .append("\n").append(block(event.comment()));
          }
        }
      }
    }
    return text.toString();
  }

  private static String block(String content) {
    String fence = "~~~";
    while (content.contains(fence)) {
      fence += "~";
    }
    return "\n" + fence + "\n" + content + "\n" + fence + "\n";
  }
}
