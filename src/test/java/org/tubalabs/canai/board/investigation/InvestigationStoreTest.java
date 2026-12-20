package org.tubalabs.canai.board.investigation;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.board.investigation.ExchangeDbo.Status;
import org.tubalabs.canai.board.investigation.InvestigationStore.Card;
import org.tubalabs.canai.board.investigation.TurnDbo.Kind;

class InvestigationStoreTest {
  private InvestigationStore store;
  private InvestigationFiles files;

  @BeforeEach
  void setup(@TempDir Path checkout) throws IOException {
    store = new InvestigationStore(checkout);
    files = new InvestigationFiles(checkout);
  }

  @Test
  void expiresUnchangedInvestigationSummaries() throws IOException {
    final InvestigationDbo item = investigation("Original", 1);
    store.list(10, Instant.EPOCH);
    final InvestigationDbo changed = item.toBuilder().title("External edit").build();
    files.save(files.home(item.id()).resolve("investigation.yml"), changed);
    assertThat(store.list(10, Instant.ofEpochSecond(9)).getFirst().item()).isEqualTo(item);
    assertThat(store.list(10, Instant.ofEpochSecond(10)).getFirst().item()).isEqualTo(changed);
  }

  @Test
  void ordersByLatestChatAnswerAndMovesOnlyWhenTheNextAnswerArrives() throws IOException {
    final InvestigationDbo first = investigation("First", 1);
    final InvestigationDbo second = investigation("Second", 2);
    final TurnDbo answer = turn(first, 1, Kind.CHAT, Status.COMPLETED, 3);
    turn(second, 1, Kind.CHAT, Status.COMPLETED, 4);
    turn(first, 2, Kind.BREAKDOWN, Status.COMPLETED, 5);
    turn(first, 3, Kind.CHAT, Status.FAILED, 6);
    turn(first, 4, Kind.CHAT, Status.STOPPED, 7);
    final InvestigationDbo renamed = first.toBuilder().title("Renamed")
        .modified(Instant.ofEpochSecond(8)).build();
    store.save(renamed);
    final TurnDbo pending = turn(renamed, 5, Kind.CHAT, Status.RUNNING, 9);

    final List<Card> cards = store.list();
    assertThat(cards).extracting(Card::item).containsExactly(second, renamed);
    assertThat(cards.getLast().activity()).isEqualTo(Instant.ofEpochSecond(3));
    assertThat(cards.getLast().answers()).containsExactly(answer.id());

    store.exchanges().finish(pending, Status.COMPLETED, Optional.empty(), Optional.empty());
    assertThat(store.list()).extracting(Card::item).containsExactly(renamed, second);
  }

  @Test
  void listsUnansweredInvestigationsAfterRepliesNewestCreatedFirst() throws IOException {
    final InvestigationDbo answered = investigation("Answered", 1);
    turn(answered, 1, Kind.CHAT, Status.COMPLETED, 2);
    final InvestigationDbo waiting = investigation("Waiting", 3);
    final InvestigationDbo empty = investigation("Empty", 4);
    turn(waiting, 1, Kind.CHAT, Status.RUNNING, 5);

    assertThat(store.list()).extracting(Card::item).containsExactly(answered, empty, waiting);
  }

  @Test
  void keepsArchiveOrderedByActivity() throws IOException {
    final InvestigationDbo answered = investigation("Answered", 1);
    turn(answered, 1, Kind.CHAT, Status.COMPLETED, 2);
    store.save(answered.toBuilder().archived(true).modified(Instant.ofEpochSecond(3)).build());
    final InvestigationDbo empty = investigation("Empty", 4);
    store.save(empty.toBuilder().archived(true).build());

    assertThat(store.list()).extracting(Card::activity)
        .containsExactly(Instant.ofEpochSecond(4), Instant.ofEpochSecond(3));
  }

  private InvestigationDbo investigation(String title, long created) throws IOException {
    final Instant time = Instant.ofEpochSecond(created);
    final InvestigationDbo item = new InvestigationDbo(UUID.randomUUID(), title, false, time, time);
    store.save(item);
    return item;
  }

  private TurnDbo turn(InvestigationDbo item, int sequence, Kind kind, Status status, long second)
      throws IOException {
    final Instant time = Instant.ofEpochSecond(second);
    final TurnDbo turn = new TurnDbo(item.id(), UUID.randomUUID(), sequence, kind, time,
        Optional.empty());
    files.save(files.turn(turn).resolve("metadata.yml"), turn);
    final ExchangeDbo exchange = ExchangeDbo.begin(turn.id(), 1).toBuilder()
        .started(time).status(status)
        .completed(status == Status.RUNNING ? Optional.empty() : Optional.of(time)).build();
    files.save(files.attempt(turn, exchange).resolve("metadata.yml"), exchange);
    return turn;
  }
}
