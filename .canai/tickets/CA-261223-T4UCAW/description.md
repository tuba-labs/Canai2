Let users install reusable ticket templates, fill their placeholders manually or through investigations, and request read-only feature checks for human review.

**Board settings**
- In Board settings → Ticket templates, offer five editable templates for installation on the current board — Use case, Bug report, UI change, Restore behavior and Test feature.
- Give each template a useful pattern for its task. For example, UI change can start with `In view at ${url}`. The Test feature template selects the new **Test feature** ticket type.

**Placeholders**
- Support `${name}` in included titles, descriptions and testable goals. Keep the saved pattern intact.
- From **Create Ticket**, prompt once per distinct name before opening the editable draft. Substitute the same value wherever the name appears. Allow blank values and preserve normal ticket validation.
- Skip the prompt for templates without placeholders. Preserve omitted-field defaults and subsequent edits.
- In investigations, pass the patterns to the AI to fill from context for each ticket without asking humans for values. Allow blanks. Preserve template requirements and goals without appending the raw patterns again, including in resumed batches.

**Test feature**
- Support this type in the ticket editor, templates and investigation drafts. Follow the Implementation workflow except for execution and handoff.
- Use a dedicated testing prompt with read-only access on the test board, including on resume. Run only the requested checks and report observations, failures and anything that could not be verified.
- Make no repository edits, fixes, permanent test additions, commits, merges or publications.
- Send every completed report to **Test** for human review, regardless of outcome. Allow human review without a testing commit.