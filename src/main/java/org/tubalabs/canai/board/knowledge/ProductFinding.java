package org.tubalabs.canai.board.knowledge;

/** Evidence stays with the review, separate from the proposed catalog text. */
public record ProductFinding(String category, Kind kind, String summary, String content,
                             String quote, String source, String justification) {
  public enum Kind {
    PRODUCT, TECHNICAL
  }

  public ProductFinding {
    new KnowledgeRequest(KnowledgeRequest.Kind.PRODUCT, summary, category, content);
  }
}
