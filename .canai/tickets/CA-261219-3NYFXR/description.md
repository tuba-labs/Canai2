## Purpose

Give product users a chronological development log showing what was implemented, how it works and what happened during testing. Keep the reports short and useful, including unsuccessful implementations and withdrawn features.

## Implementation agent contract

Introduce `implementation-v6` for both implementation and implementation resume, retaining compatibility with saved replies from previous versions. Extend the successful `implemented` outcome with a required `report` object while preserving existing fields and other workflow outcomes.

```json
{
  "report": {
    "paragraphs": [
      "Board filters are now remembered between visits.",
      "Select your preferred categories and return to the board to restore your selection automatically."
    ],
    "images": [
      {
        "file": "filters.png",
        "alt": "Board filter menu showing selected categories"
      }
    ]
  }
}
```

Require two to four nonblank paragraphs and zero to four images with validated filenames and nonblank alternative text. Ask the implementation agent to explain the feature and demonstrate its use in language intended for product users. Reuse screenshots captured during verification where useful. Supply a dedicated writable report directory outside the source checkout and validate referenced images before importing them. Keep report assets out of implementation commits.

Generate the report during the existing implementation invocation. Canai supplies the remaining content and handles rendering and publication without additional LLM calls.

## Static blog

Generate a static HTML blog index and one permanent article URL per ticket, using a shared template and stylesheet. Each article contains the ticket title, publication timestamp, status, implementation paragraphs, optional screenshots and testable goals with their recorded results.

Provide a project setting named `Include ticket details and timing in blog posts`. When enabled, include a link to a separate static ticket details page with ticket information and an agent-time breakdown similar to the existing ticket view. Capture the setting when the article is first published. Subsequent setting changes affect new articles only, including when older articles receive updates.

## Publication lifecycle

Publish automatically as soon as a verified implementation enters testing. Republish the article when testing is approved or rejected, appending dated results and conclusions. Preserve previous testing iterations and distinguish corrections, resubmission and confirmed withdrawal. Include a replacement-ticket reference when an explicit relationship is available. Do not automatically create replacement tickets.

Use recorded workflow evidence and actual goal results. A completed revert can produce the conclusion `Withdrawn`. A queued revert or generic Done status alone cannot establish that conclusion.

Each publication is a historical snapshot. Canai remains the source of truth. The published site must work independently of a running Canai instance, with no live API calls or synchronization back into Canai.

## Publishing and extension points

Use GitHub Pages on a dedicated `gh-pages` branch as the first publishing implementation. Keep report content independent of presentation. Publish immutable snapshots through a `ReportPublisher` interface and expose a typed `ReportPublished` notification hook after successful publication or republication. Include the event type, ticket identifier, article URL and relevant update information so future Discord, Matrix and email integrations can consume it.

Keep publishing failures independent of ticket processing. Make retries safe against duplicate log entries and announcements. Limit public output to intended report content, excluding internal prompts, credentials, private feedback and unrelated attachments.

## Scope and review decisions

Exclude messenger implementations, email delivery, separate LLM-generated summaries, additional technical articles and live reporting endpoints from this proof of concept.

Confirm during design how projects opt into public publishing, the default for publishing ticket details, and the exact approval trigger. The existing workflow distinguishes passed goals, Ready for history and release acceptance. Publication must begin at testing and must not wait for release acceptance.