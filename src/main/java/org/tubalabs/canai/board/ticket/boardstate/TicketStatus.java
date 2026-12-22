package org.tubalabs.canai.board.ticket.boardstate;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.List;
import java.util.Objects;

/**
 * A board stage. Each stage exposes the substates it owns.
 */
public abstract sealed class TicketStatus {
  public static final Todo TODO = new Todo();
  public static final Running RUNNING = new Running();
  public static final Test TEST = new Test();
  public static final Done DONE = new Done();
  private static final List<TicketStatus> STATUSES = List.of(TODO, RUNNING, TEST, DONE);

  private final String name;

  private TicketStatus(String name) {
    this.name = name;
  }

  @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
  public static TicketStatus valueOf(String name) {
    Objects.requireNonNull(name);
    for (final TicketStatus status : STATUSES) {
      if (status.name.equals(name)) {
        return status;
      }
    }
    throw new IllegalArgumentException("Unknown ticket status: " + name);
  }

  @JsonValue
  public final String name() {
    return name;
  }

  @Override
  public final String toString() {
    return name;
  }

  public static final class Todo extends TicketStatus {
    private Todo() {
      super("TODO");
    }
  }

  public static final class Running extends TicketStatus {
    private final Substates substates = new Substates();

    private Running() {
      super("RUNNING");
    }

    public Substates substate() {
      return substates;
    }

    public static final class Substates {
      public final Step CODE_HEALTH = new Step("CODE_HEALTH");
      public final Step DREAMING = new Step("DREAMING");
      public final Step YOLO_PLAN = new Step("YOLO_PLAN");
      public final Step YOLO_EXECUTE = new Step("YOLO_EXECUTE");
      public final Step MAINTENANCE_PLAN = new Step("MAINTENANCE_PLAN");
      public final Step MAINTENANCE_EXECUTE = new Step("MAINTENANCE_EXECUTE");
      public final Step MAINTENANCE_VERIFY = new Step("MAINTENANCE_VERIFY");
      public final Step DESIGNING = new Step("DESIGNING");
      public final Step MICRO_IMPLEMENTATION = new Step("MICRO_IMPLEMENTATION");
      public final Step IMPLEMENTING = new Step("IMPLEMENTING");
      public final Step MERGING = new Step("MERGING");
      public final Step REVERTING = new Step("REVERTING");
      public final Step PREPARING_RELEASE = new Step("PREPARING_RELEASE");
      public final Step PREPARATION_FAILED = new Step("PREPARATION_FAILED");
      public final Step ARCHIVING = new Step("ARCHIVING");
      public final Step AWAITING_ACCEPTANCE = new Step("AWAITING_ACCEPTANCE");
      public final Step RELEASING = new Step("RELEASING");
      public final Step CANCELING = new Step("CANCELING");
      public final Step DONE = new Step("DONE");

      private Substates() {
      }
    }

    public static final class Step implements TicketSubState {
      private final String name;

      private Step(String name) {
        this.name = name;
      }

      @Override
      public Running status() {
        return RUNNING;
      }

      @Override
      public String name() {
        return name;
      }

      @Override
      public String toString() {
        return name;
      }
    }
  }

  public static final class Test extends TicketStatus {
    private Test() {
      super("TEST");
    }
  }

  public static final class Done extends TicketStatus {
    private Done() {
      super("DONE");
    }
  }
}
