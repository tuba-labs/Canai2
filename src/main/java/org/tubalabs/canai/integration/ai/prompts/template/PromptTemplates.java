package org.tubalabs.canai.integration.ai.prompts.template;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.integration.ai.prompts.PromptCatalog;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.template.PromptReview.Choice;
import org.tubalabs.canai.integration.ai.prompts.template.PromptTemplate.Origin;

/** One editable scope. Inherited text is always read from the next scope. */
public class PromptTemplates {
  private final PromptCatalog catalog;
  private final PromptOverrides files;
  private final Origin origin;
  private final Lookup inherited;

  public PromptTemplates(PromptCatalog catalog, Path root, Path directory, Origin origin,
      Lookup inherited) {
    this(catalog, new PromptOverrideFiles(root, directory), origin, inherited);
  }

  public PromptTemplates(PromptCatalog catalog, PromptOverrides files, Origin origin,
      Lookup inherited) {
    this.catalog = catalog;
    this.files = files;
    this.origin = origin;
    this.inherited = inherited;
  }

  public PromptFragments fragments() {
    return new PromptFragments(this::get);
  }

  public CommonInstructions common() throws IOException {
    return new CommonInstructions(get(PromptType.COMMON_INSTRUCTIONS), catalog, this);
  }

  public PromptTemplate withoutKnowledge(PromptTemplate template) throws IOException {
    return new PromptTemplate(template.type(), template.origin(),
        get(PromptType.KNOWLEDGE_DISABLED).text().strip() + "\n"
            + CommonInstructions.omitKnowledge(template.text()));
  }

  public List<PromptType> list() {
    return catalog.types();
  }

  public PromptTemplate get(PromptType type) throws IOException {
    final String filename = filename(type);
    final Optional<String> text;
    try {
      text = files.text(filename);
    } catch (final IOException e) {
      throw new IOException("Cannot read " + origin + " prompt " + type + " at " + filename, e);
    }
    return text.isPresent() ? override(type, text.orElseThrow())
        : inherited.get(type);
  }

  private PromptTemplate override(PromptType type, String text) {
    return validate(type, origin, text);
  }

  public static PromptTemplate validate(PromptType type, Origin origin, String text) {
    final PromptTemplate template = new PromptTemplate(type, origin, text);
    if (type == PromptType.PRODUCT_DISCOVERY && !template.variables().contains("productScope")) {
      throw new IllegalArgumentException("Product discovery requires ${productScope}.");
    }
    if (type == PromptType.KNOWLEDGE_AUDIT && !template.variables().contains("auditEntries")) {
      throw new IllegalArgumentException("Auditing knowledge requires ${auditEntries}.");
    }
    if (type == PromptType.DREAM_UPDATE && !template.variables().contains("dreamEvidence")) {
      throw new IllegalArgumentException("Updating knowledge requires ${dreamEvidence}.");
    }
    if (type == PromptType.REPAIR && !template.variables().contains("blocker")) {
      throw new IllegalArgumentException("Repair requires ${blocker}.");
    }
    if (type == PromptType.INSTRUCTION_DRAFT
        && !template.variables().contains("instructionDraft")) {
      throw new IllegalArgumentException("Instruction drafting requires ${instructionDraft}.");
    }
    if (type == PromptType.ADVICE
        && !template.variables().containsAll(PromptVariables.forType(type))) {
      throw new IllegalArgumentException("Advice requires both ${blocker} and ${message}.");
    }
    if (type == PromptType.INVESTIGATION_INTERVIEW
        && !template.variables().containsAll(PromptVariables.forType(type))) {
      throw new IllegalArgumentException(
          "Interviews require ${repository}, ${attachments} and ${message}.");
    }
    return template;
  }

  public void save(PromptType type, String text) throws IOException {
    final PromptTemplate validated = override(type, text);
    synchronized (type) {
      final String bundled = catalog.bundled(type).text();
      files.save(filename(type), new PromptOverrideDbo(validated.text(), bundled));
    }
  }

  public void reset(PromptType type) throws IOException {
    synchronized (type) {
      files.reset(filename(type));
    }
  }

  public List<PromptType> updates() throws IOException {
    if (!files.directoryExists()) {
      return List.of();
    }
    final List<PromptType> updates = new ArrayList<>();
    for (final PromptType type : list()) {
      synchronized (type) {
        final String bundled = catalog.bundled(type).text();
        if (files.inspect(filename(type), bundled).filter(item -> item.hasUpdate(bundled))
            .isPresent()) {
          updates.add(type);
        }
      }
    }
    return List.copyOf(updates);
  }

  public PromptReview review(PromptType type) throws IOException {
    synchronized (type) {
      final String bundled = catalog.bundled(type).text();
      final Optional<PromptOverrideDbo> local = files.inspect(filename(type), bundled);
      return new PromptReview(type, local.map(PromptOverrideDbo::text),
          local.map(PromptOverrideDbo::reviewedDefault), bundled, inherited.get(type));
    }
  }

  public void apply(PromptType type, String revision, Choice choice, String text)
      throws IOException {
    // Board services are reopened per request. All scopes of this prompt share this lock.
    synchronized (type) {
      synchronized (files) {
        applyReviewed(type, revision, choice, text);
      }
    }
  }

  private void applyReviewed(PromptType type, String revision, Choice choice, String text)
      throws IOException {
    final PromptReview review = review(type);
    if (!review.revision().equals(revision)) {
      throw new StalePromptReviewException();
    }
    switch (choice) {
      case KEEP -> {
        if (review.overrideText().isEmpty()) {
          throw new IllegalArgumentException("There is no override to keep.");
        }
        files.acknowledge(filename(type), review.bundled());
      }
      case USE_BUNDLED -> {
        if (review.hasCustomAppDefault()) {
          save(type, review.bundled());
        } else {
          reset(type);
        }
      }
      case INHERIT -> reset(type);
      case SAVE -> save(type, text);
    }
  }

  private String filename(PromptType type) {
    return catalog.definition(type).filename();
  }

  @FunctionalInterface
  public interface Lookup {
    PromptTemplate get(PromptType type) throws IOException;
  }
}
