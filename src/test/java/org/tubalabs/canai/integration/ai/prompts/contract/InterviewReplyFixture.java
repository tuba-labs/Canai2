package org.tubalabs.canai.integration.ai.prompts.contract;

public final class InterviewReplyFixture {
  public static final String REPLY = """
      {"outcome":"needs_input","questions":[
      "Which format?\\n\\n- CSV opens in spreadsheets but flattens nested records.\\n\
      - JSON preserves nested records but requires an importer.\\n\\n\
      **Recommendation** CSV, because the export contains flat rows.",
      "Who receives the export?\\n\\nFinance only limits access. All departments can use it \
      but access expands.\\n\\n\
      **Recommendation** Finance only, because the export contains financial records.",
      "Which layout do you prefer?\\n\\nA compact layout fits more rows. A spacious layout \
      is easier to scan. The choice depends on your preferred reading density."],
      "progress":"Found the settings."}
      """;

  private InterviewReplyFixture() {
  }
}
