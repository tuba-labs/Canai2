Update **Knowledge → Category merges → Discover equivalent categories** to provide progress feedback consistent with other long-running AI operations.

Discovery currently relies on the generic progress strip displayed at the top of the page by the shared form submission handler. This makes it difficult to associate the progress indication with the action that initiated it.

## Expected behaviour

- Display an inline, indeterminate native progress bar near the discovery button while the request is running.
- Match the green appearance, dimensions and visual conventions of the existing AI rewrite and investigation progress bars.
- Display a fixed, descriptive status message such as “Comparing categories…” throughout the operation.
- Keep the progress indicator and status accessible while the form is busy.
- Prevent duplicate submissions and suppress the generic progress strip for this operation.
- Clear the inline progress indication when the request finishes or fails. Preserve existing result notices, error handling and the ability to retry.

## Constraints

Reuse the existing form submission lifecycle and progress conventions where practical. Preserve restart protection, session handling, discovery eligibility checks and human approval of category merges.

Keep the generic progress indicator available for ordinary requests. Preserve the existing synchronous discovery backend and Dreaming behaviour.

Live AI progress messages, backend streaming, percentage estimates and changes to unrelated views are outside scope.