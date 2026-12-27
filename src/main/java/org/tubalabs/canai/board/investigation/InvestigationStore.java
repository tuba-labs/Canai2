package org.tubalabs.canai.board.investigation;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.IntSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.tubalabs.canai.board.CacheLifetimesDbo;
import org.tubalabs.canai.board.investigation.Conversation.Turn;
import org.tubalabs.canai.board.investigation.ExchangeDbo.Status;
import org.tubalabs.canai.board.investigation.TurnDbo.Kind;
import org.tubalabs.canai.board.knowledge.KnowledgeRequest;
import org.tubalabs.canai.board.memories.CategoryAliases;
import org.tubalabs.canai.board.memories.CategoryApplication;
import org.tubalabs.canai.board.memories.CategoryDecisionDbo;
import org.tubalabs.canai.board.memories.InvestigationKnowledge;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentReferences;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.board.ticket.input.InterviewResults;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.export.AttemptExports;
import org.tubalabs.canai.integration.ai.preparation.Preparation;
import org.tubalabs.canai.integration.ai.prompts.PromptInput.Investigation.File;
import org.tubalabs.canai.integration.ai.prompts.contract.AnswerFile;
import org.tubalabs.canai.tools.BoardFileSize;

/** Board listing uses message headers and review metadata. Writes serialize per conversation. */
public final class InvestigationStore {
  private final Map<UUID, Card> summaries = new HashMap<>();
  private final Map<UUID, List<String>> discussion = new HashMap<>();
  private Instant loaded = Instant.MIN;
  private final InvestigationFiles files;
  private final boolean local;
  private final IntSupplier lifetimeSeconds;
  private final InvestigationAttachments attachments;
  private final InvestigationMessages messages;
  private final InvestigationCategories categories;
  private final InvestigationLive live;
  private final InvestigationExchanges exchanges;
  private final SuggestionRejections rejections;
  final PromotionReceipts receipts;
  final PromotionAttempts attempts;

  public InvestigationStore(Path checkout) throws IOException {
    this(checkout, false);
  }

  public InvestigationStore(Path checkout, boolean local) throws IOException {
    this(checkout, local, CacheLifetimesDbo.DEFAULTS::investigations);
  }

  public InvestigationStore(Path checkout, boolean local, IntSupplier lifetimeSeconds)
      throws IOException {
    this.lifetimeSeconds = lifetimeSeconds;
    this.local = local;
    files = new InvestigationFiles(checkout);
    attachments = new InvestigationAttachments(files);
    exchanges = new InvestigationExchanges(files);
    receipts = new PromotionReceipts(files);
    attempts = new PromotionAttempts(files);
    rejections = new SuggestionRejections(files);
    live = new InvestigationLive(files, attachments);
    categories = new InvestigationCategories(files);
    messages = new InvestigationMessages(files, attachments, live,
        categories, exchanges, receipts, attempts, rejections);
  }

  public void resolveCategoriesWith(Supplier<CategoryAliases> index) {
    categories.resolveWith(index);
  }

  public List<Preparation> preparations() throws IOException {
    final List<Preparation> timings = new ArrayList<>();
    for (final Card card : list()) {
      for (final TurnDbo turn : messages.list(card.item().id())) {
        for (final ExchangeDbo attempt : exchanges.history(turn)) {
          attempt.preparation().ifPresent(timings::add);
        }
      }
    }
    return List.copyOf(timings);
  }

  /** A submitted reply owns its results even when the following exchange is retried. */
  public synchronized InterviewResults interviewResults(Predicate<Instant> period)
      throws IOException {
    InterviewResults results = InterviewResults.EMPTY;
    for (final Card card : list()) {
      for (final TurnDbo turn : messages.list(card.item().id())) {
        if (turn.interview().filter(InterviewStep.REPLY::equals).isPresent()
            && period.test(turn.created())) {
          results = results.plus(turn.results().orElse(InterviewResults.EMPTY));
        }
      }
    }
    return results;
  }

  public TicketCreation creation(Conversation chat, UUID turn) {
    if (local || chat.header().privateChat()) {
      throw new InvestigationConflict("YOLO investigations cannot create tickets.");
    }
    return new TicketCreation(this, files, chat, turn);
  }

  public boolean local() {
    return local;
  }

  public Path workspace(UUID id) throws IOException {
    if (!header(id).yolo()) {
      throw new InvestigationConflict("Expected a YOLO investigation.");
    }
    final Path workspace = files.home(id).resolve("workspace");
    files.createDirectories(workspace);
    return workspace;
  }

  public InvestigationLive live() {
    return live;
  }

  public String stageInput(Conversation chat, UUID id, InvestigationMessage message)
      throws IOException {
    final Turn current = chat.latest().orElseThrow();
    if (current.attempt().status() != Status.RUNNING || current.message().kind() != Kind.CHAT
        || current.message().interview().isPresent() || message.kind() != Kind.CHAT) {
      throw new InvestigationConflict("Live input requires a running discussion.");
    }
    validate(chat, message);
    return live.stage(chat, id, message);
  }

  public InvestigationExchanges exchanges() {
    return exchanges;
  }

  public InvestigationDbo create(String title) throws IOException {
    final Instant now = Instant.now();
    final InvestigationDbo item = new InvestigationDbo(UUID.randomUUID(), title.strip(), false,
        now, now);
    files.prepareIgnoredDirectory(files.root);
    save(item);
    return item;
  }

  public void apply(Conversation chat, CategoryDecisionDbo choice, CategoryApplication catalog)
      throws IOException {
    final Turn turn = chat.categoryRequest(choice.exchange());
    catalog.apply(chat.header().sourceCategory().orElseThrow(),
        turn.categoryChange().orElseThrow(), choice);
    files.save(files.attempt(turn.message(), turn.attempt()).resolve("category.yml"), choice);
  }

  public void decide(Conversation chat, KnowledgeDecisionDbo decision,
      InvestigationKnowledge catalog) throws IOException {
    final Turn turn = chat.request(decision.exchange());
    final KnowledgeRequest request = turn.saveRequest().orElseThrow();
    switch (decision.action()) {
      case REJECT -> { }
      case PROPOSE -> catalog.reviews().propose(decision.exchange(), request);
      case LESSON -> {
        if (request.kind() != KnowledgeRequest.Kind.PRODUCT) {
          throw new InvestigationConflict("Only Product knowledge can be accepted as a Lesson.");
        }
        final KnowledgeRequest lesson = new KnowledgeRequest(KnowledgeRequest.Kind.LESSON,
            request.summary(), request.category(), request.content());
        catalog.save(decision.exchange(), lesson, Optional.empty(), "");
      }
      case APPROVE, OVERWRITE -> catalog.save(decision.exchange(), request, decision.target(),
          decision.expected());
    }
    files.save(files.attempt(turn.message(), turn.attempt()).resolve("knowledge.yml"), decision);
  }

  public void save(InvestigationDbo item) throws IOException {
    if (item.privateChat() != local) {
      throw new InvestigationConflict("The investigation mode cannot change.");
    }
    files.save(files.home(item.id()).resolve("investigation.yml"), item);
    invalidate(item.id());
  }

  public void rejectSuggestion(Conversation chat, UUID turn, int number) throws IOException {
    attempts.requireIdle(chat);
    rejections.reject(chat.suggestions(turn), number);
    invalidate(chat.header().id());
  }

  public void undoRejection(Conversation chat, UUID turn, int number) throws IOException {
    attempts.requireIdle(chat);
    rejections.undo(chat.suggestions(turn), number);
    invalidate(chat.header().id());
  }

  private InvestigationDbo header(UUID id) throws IOException {
    final Path file = files.home(id).resolve("investigation.yml");
    if (!files.regular(file)) {
      throw new NoSuchElementException("Unknown investigation");
    }
    final InvestigationDbo item = files.read(file, InvestigationDbo.class);
    if (!item.id().equals(id) || item.privateChat() != local) {
      throw new IOException("Invalid investigation identity.");
    }
    return item;
  }

  synchronized void invalidate(UUID id) {
    summaries.remove(id);
    discussion.remove(id);
  }

  public List<String> searchableMessages(Card card) throws IOException {
    final UUID id = card.item().id();
    synchronized (this) {
      if (card == summaries.get(id) && discussion.containsKey(id)) {
        return discussion.get(id);
      }
    }
    final List<String> messages = DiscussionText.messages(read(id));
    synchronized (this) {
      if (card == summaries.get(id)) {
        discussion.put(id, messages);
      }
    }
    return messages;
  }

  public List<Card> list() throws IOException {
    return list(Instant.now());
  }

  public synchronized void clearSummaries() {
    summaries.clear();
    discussion.clear();
    loaded = Instant.MIN;
  }

  public synchronized List<Card> list(Instant now) throws IOException {
    if (!now.isBefore(loaded.plusSeconds(lifetimeSeconds.getAsInt()))) {
      clearSummaries();
      loaded = now;
    }
    final List<Card> cards = new ArrayList<>();
    for (final Path dir : files.children(files.root)) {
      final UUID id = TicketFields.uuid(dir.getFileName().toString());
      if (!files.regular(dir.resolve("investigation.yml"))) {
        continue;
      }
      final Card cached = summaries.get(id);
      cards.add(cached == null ? summarize(header(id)) : cached);
    }
    return cards.stream().sorted(Comparator
        .comparing(Card::activity, Comparator.reverseOrder())
        .thenComparing(card -> card.item().id())).toList();
  }

  public InvestigationHistory history(UUID id, String revision) throws IOException {
    final List<InvestigationHistory.Turn> turns = new ArrayList<>();
    final Card card = summarize(header(id), (turn, history) ->
        turns.add(new InvestigationHistory.Turn(turn, history)), false);
    if (card.item().archived() || !card.revision().equals(revision)) {
      throw new InvestigationConflict("Select the current investigation on the board.");
    }
    final Optional<TurnDbo> latest = turns.reversed().stream()
        .map(InvestigationHistory.Turn::message).filter(turn -> turn.kind() == Kind.CHAT)
        .findFirst();
    return new InvestigationHistory(card.item(),
        latest.isPresent() ? categories.list(latest.get()) : List.of(), List.copyOf(turns));
  }

  private Card summarize(InvestigationDbo item) throws IOException {
    return summarize(item, (turn, history) -> {}, true);
  }

  private Card summarize(InvestigationDbo item, BiConsumer<TurnDbo, List<ExchangeDbo>> collect,
      boolean cache) throws IOException {
    final List<TurnDbo> turns = messages.list(item.id());
    final Map<UUID, List<ExchangeDbo>> interviews = new HashMap<>();
    final List<InvestigationUsage.Attempt> measured = new ArrayList<>();
    final List<UUID> answers = new ArrayList<>();
    Instant activity = item.modified();
    Optional<ExchangeDbo> latest = Optional.empty();
    Optional<ExchangeDbo> message = Optional.empty();
    Optional<TurnDbo> review = Optional.empty();
    for (final TurnDbo turn : turns) {
      final List<ExchangeDbo> history = exchanges.history(turn);
      collect.accept(turn, history);
      if (turn.interview().isPresent()) {
        interviews.put(turn.id(), history);
      }
      if (cache && !item.archived() && turn.kind() != Kind.REJECT) {
        InvestigationUsage.finished(history.stream()).forEach(measured::add);
      }
      final ExchangeDbo exchange = history.getLast();
      final Instant last = exchange.completed().orElse(exchange.started());
      if (last.isAfter(activity)) {
        activity = last;
      }
      latest = Optional.of(exchange);
      if (turn.kind() != Kind.COMPACT) {
        message = latest;
        review = exchange.status() == Status.COMPLETED && !turn.automatic()
            && (turn.kind().drafting()
                || files.directory(files.attempt(turn, exchange).resolve("drafts")))
            ? Optional.of(turn) : Optional.empty();
      }
      if (turn.kind().answer() && exchange.status() == Status.COMPLETED) {
        answers.add(turn.id());
      }
    }
    final List<PromotionDbo> promotions = review.isPresent()
        ? receipts.list(review.get()) : List.of();
    for (final PromotionDbo promotion : promotions) {
      final Instant published = promotion.publishedAt().orElse(activity);
      if (published.isAfter(activity)) {
        activity = published;
      }
    }
    final List<Integer> rejected = review.isPresent()
        ? rejections.list(review.get(), message.orElseThrow()) : List.of();
    final String revision = Conversation.revision(item, message, latest, promotions, rejected,
        review.isPresent() && attempts.hasPending(review.get()));
    final int waiting = review.isPresent() && !item.archived()
        ? new InvestigationSuggestions(files).waiting(
            files.attempt(review.get(), message.orElseThrow()), promotions, rejected) : 0;
    final List<TurnDbo> rounds = RequirementsInterview.rounds(item, turns, message);
    final Optional<InvestigationUsage> interview = rounds.isEmpty() ? Optional.empty()
        : Optional.of(InvestigationUsage.from(rounds.stream()
            .flatMap(turn -> interviews.get(turn.id()).stream())));
    final Instant lastActivity = activity;
    final Optional<Status> status = latest.filter(exchange ->
        exchange.completed().orElse(exchange.started()).equals(lastActivity)).map(ExchangeDbo::status);
    final Card card = new Card(item, turns.size(), activity, List.copyOf(answers), revision,
        new InvestigationUsage(List.copyOf(measured)), interview, waiting, status);
    if (cache && latest.filter(exchange -> exchange.status() == Status.RUNNING).isEmpty()) {
      summaries.put(item.id(), card);
    }
    return card;
  }

  public boolean exists(UUID id) throws IOException {
    return files.regular(files.home(id).resolve("investigation.yml"));
  }

  public String title(UUID id) throws IOException {
    return header(id).title();
  }

  /** Offline verification includes archived investigations and unfinished promotion attempts. */
  public void verify() throws IOException {
    for (final Path path : files.children(files.root)) {
      try {
        final Conversation chat = read(TicketFields.uuid(path.getFileName().toString()));
        for (final Turn turn : chat.turns()) {
          if (turn.message().automatic() && turn.attempt().status() == Status.COMPLETED) {
            creation(chat, turn.message().id()).read();
          }
          attempts.pending(turn.message());
        }
      } catch (final IOException | RuntimeException failure) {
        throw new IOException("Cannot read investigation at " + path, failure);
      }
    }
  }

  public Conversation read(UUID id) throws IOException {
    return messages.read(header(id));
  }

  public TurnDbo begin(Conversation chat, Kind kind, String text,
      List<TicketAttachmentUpload> uploads, Optional<EngineChoice> initialEngine)
      throws IOException {
    return begin(chat, new InvestigationMessage(kind, text, uploads, initialEngine,
        Optional.empty()));
  }

  public TurnDbo begin(Conversation chat, InvestigationMessage message) throws IOException {
    attempts.requireIdle(chat);
    validate(chat, message);
    final TurnDbo turn = messages.append(chat, message);
    invalidate(chat.header().id());
    return turn;
  }

  public void start(InvestigationDbo item, String text, List<TicketAttachmentUpload> uploads,
      Optional<EngineChoice> initialEngine) throws IOException {
    start(item, new InvestigationMessage(Kind.CHAT, text, uploads, initialEngine,
        Optional.empty()));
  }

  public void start(InvestigationDbo item, InvestigationMessage message) throws IOException {
    if (!message.kind().answer()) {
      throw new InvestigationConflict("Start an investigation with a message.");
    }
    if (!item.sourceTicket().equals(message.ticket().map(InvestigationTicket::id))
        || item.privateTicket() != message.ticket().filter(InvestigationTicket::privateTicket)
            .isPresent()) {
      throw new InvestigationConflict("Check the investigation ticket reference.");
    }
    if (!item.sourceCategory().equals(message.sourceCategory())) {
      throw new InvestigationConflict("Check the investigation category reference.");
    }
    if (!item.sourceDream().equals(message.dream().map(DreamSnapshot::label))) {
      throw new InvestigationConflict("Check the investigation dream reference.");
    }
    final Conversation chat = new Conversation(item, List.of());
    validate(chat, message);
    messages.create(chat, message);
    invalidate(item.id());
  }

  private void validate(Conversation chat, InvestigationMessage message) {
    if (message.context().isPresent() && (local || !chat.turns().isEmpty()
        || message.kind() != Kind.CHAT || message.interview().isPresent())) {
      throw new InvestigationConflict("Add context only to a new read-only investigation.");
    }
    final Kind kind = message.kind();
    final String text = message.text();
    final List<TicketAttachmentUpload> uploads = message.uploads();
    final Optional<EngineChoice> initialEngine = message.initialEngine();
    if (chat.header().privateChat() != local || kind.yolo() != chat.header().yolo()) {
      throw new InvestigationConflict("The investigation mode cannot change.");
    }
    if (chat.header().privateTicket() && (kind != Kind.CHAT && kind != Kind.COMPACT
        || message.interview().isPresent())) {
      throw new InvestigationConflict("Private ticket investigations are read-only.");
    }
    if (initialEngine.isPresent() && (!chat.turns().isEmpty() || !kind.answer())) {
      throw new InvestigationConflict("Choose model and effort only before the first message.");
    }
    initialEngine.ifPresent(TicketFields::ticketEngine);
    final boolean starting = message.interview().filter(InterviewStep::startsInterview).isPresent();
    if (message.order().isPresent() && kind == Kind.CHAT && !starting) {
      throw new IllegalArgumentException("Choose ticket options when placing an order.");
    }
    if (message.interview().isPresent() && chat.lastAnswer().isEmpty()) {
      throw new InvestigationConflict("Wait for a chat reply before starting an interview.");
    }
    final Optional<RequirementsInterview> active = chat.interview();
    if (message.interview().filter(InterviewStep.REPLY::equals).isPresent()) {
      if (active.isEmpty() || active.get().questions().isEmpty()) {
        throw new InvestigationConflict("There are no interview questions to answer.");
      }
    } else if (active.isPresent() && kind != Kind.COMPACT
        && (!active.get().ready() || !active.get().draft().equals(message))) {
      throw new InvestigationConflict("Finish or end the interview first.");
    }
    if (kind.answer() && (!starting && text.isBlank() && uploads.isEmpty()
        || text.length() > 100000)) {
      throw new IllegalArgumentException("Enter a message or attach a file (100,000 characters).");
    }
    if (kind == Kind.COMPACT && (!text.isEmpty() || !uploads.isEmpty()
        || chat.lastAnswer().flatMap(ExchangeDbo::thread).isEmpty())) {
      throw new InvestigationConflict("Compaction requires an existing investigation session.");
    }
    if (!chat.header().yolo() && kind != Kind.CHAT && chat.lastAnswer().isEmpty()) {
      throw new InvestigationConflict("Wait for a chat reply before creating tickets.");
    }
    final Set<UUID> ids = new HashSet<>(chat.files().map(InvestigationFileDbo::id).toList());
    if (uploads.stream().anyMatch(upload -> !ids.add(upload.id()))
        || !ids.containsAll(TicketAttachmentReferences.in(text))) {
      throw new IllegalArgumentException("Check the attachment references.");
    }
  }

  public TurnDbo retry(Conversation chat) throws IOException {
    final Turn turn = chat.latest().orElseThrow();
    if (turn.message().interview().isPresent() && chat.interview().isEmpty()) {
      throw new InvestigationConflict("This interview has ended.");
    }
    if (chat.header().yolo() || turn.message().kind() == Kind.COMPACT
        || turn.attempt().status() != Status.FAILED
        && turn.attempt().status() != Status.STOPPED) {
      throw new InvestigationConflict("Only a failed or stopped message can be retried.");
    }
    exchanges.begin(turn.message(), turn.attempt().number() + 1);
    invalidate(chat.header().id());
    return turn.message();
  }

  public Optional<String> firstKnowledgeRevision(UUID id) throws IOException {
    final Path revision = files.home(id).resolve("knowledge-revision.txt");
    return local || !files.regular(revision) ? Optional.empty()
        : Optional.of(files.text(revision));
  }

  public String firstContext(UUID id) throws IOException {
    final Path context = files.home(id).resolve("context.md");
    return local || !files.regular(context) ? "" : files.text(context);
  }

  public List<String> contextCategories(TurnDbo turn) throws IOException {
    return categories.list(files.turn(turn).resolve("context"), turn.id());
  }

  public Set<UUID> referencedInvestigations(UUID id) throws IOException {
    return local ? Set.of() : new InvestigationReferences(files).targets(id);
  }

  public String sourceContext(InvestigationDbo item) throws IOException {
    if (item.sourceDream().isPresent()) {
      return files.text(files.home(item.id()).resolve("dream.md"));
    }
    return item.sourceTicket().isEmpty() ? ""
        : files.text(files.home(item.id()).resolve("ticket.md"));
  }

  public void answerFiles(Turn turn, List<AnswerFile> answer, AttemptExports outputs)
      throws IOException {
    final ExchangeDbo current = exchanges.latest(turn.message());
    if (!current.id().equals(turn.attempt().id()) || current.status() != Status.RUNNING) {
      throw new InvestigationConflict("This message already ended.");
    }
    attachments.stageAnswer(turn, answer, outputs);
  }

  public List<File> references(Conversation chat, boolean all) throws IOException {
    final List<File> result = new ArrayList<>();
    final Turn current = chat.turns().getLast();
    final Set<UUID> mentioned = TicketAttachmentReferences.in(current.text());
    for (final InvestigationFileDbo file : chat.files().toList()) {
      if (!all && !current.attachments().contains(file) && !mentioned.contains(file.id())) {
        continue;
      }
      result.add(attachments.reference(chat.header().id(), file));
    }
    return result;
  }

  void requireTicketFile(UUID id, InvestigationFileDbo file) throws IOException {
    BoardFileSize.requireFits(file.size());
    final long size = files.fileAttributes(attachments.content(id, file)).size();
    BoardFileSize.requireFits(size);
    if (size != file.size()) {
      throw new InvestigationConflict("Attachment size changed. Review the selected files.");
    }
  }

  public InputStream open(UUID id, InvestigationFileDbo file) throws IOException {
    return files.input(attachments.content(id, file));
  }

  public void requireIdle(Conversation chat) throws IOException {
    attempts.requireIdle(chat);
  }

  public synchronized void delete(UUID id) throws IOException {
    attempts.requireIdle(read(id));
    files.discard(files.home(id));
    invalidate(id);
  }

  public record Card(InvestigationDbo item, int turns, Instant activity, List<UUID> answers,
                     String revision, InvestigationUsage usage,
                     Optional<InvestigationUsage> interviewUsage, int pendingSuggestions,
                     Optional<Status> latestStatus) {
    public boolean ongoingInterview() {
      return interviewUsage.isPresent();
    }

    public String when() {
      return DateTimeFormatter.ofPattern("dd MMM HH:mm").withZone(ZoneId.systemDefault())
          .format(activity);
    }
  }
}
