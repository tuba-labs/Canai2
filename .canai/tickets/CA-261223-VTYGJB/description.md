## Purpose

Users must be able to tell from the progress indicator whether they can safely navigate away. The current lightweight progress strip and inline progress bars can appear during operations that depend on the current page remaining open. This creates a misleading impression that work will continue independently.

## Progress indicator rules

Apply the following conventions throughout Canai.

- **Modal progress** whenever navigating away could interrupt work, discard a meaningful result or leave a submission unconfirmed. Prevent accidental navigation and duplicate submissions while the operation requires the user to remain on the page.
- **Inline progress** for confirmed background operations that continue independently of the browser and whose results remain available when the user returns.
- **Lightweight global progress** for disposable requests such as filtering, loading history and refreshing display data. Keep quick requests and background polling unobtrusive.

Determine the appropriate indicator from navigation safety throughout the operation. A request that starts background work may require modal progress until the server confirms acceptance, followed by inline progress while the background work continues.

## Application-wide correction

Review all existing progress indicators and their request lifecycles, including shared form submissions and individually implemented operations. Replace every unsafe non-blocking progress indicator with consistent modal progress.

Cover investigation ticket creation and registration, AI suggestions and rewrites, category discovery, board connection, publishing, settings changes, report preparation and other affected operations. Inspect the actual execution and persistence behavior of each operation when determining whether navigation is safe.

Reuse existing modal progress patterns and shared request handling where practical. Preserve session checks, restart protection, existing submission safeguards, supported cancellation behavior and error recovery. An interrupted or unconfirmed write must never be automatically resubmitted.

## Category discovery

The recently introduced inline progress bar for **Discover equivalent categories** must follow the new navigation safety rule. Display its indeterminate green progress bar and fixed “Comparing categories…” status in a modal while discovery runs. Preserve the existing synchronous backend, eligibility checks, human approval requirements and result notices. Live AI updates, percentage estimates and backend streaming remain outside scope.

## Presentation and accessibility

Use a consistent native green progress bar, an accessible name and a descriptive status message. Preserve meaningful progress estimates where available. Keep progress indeterminate when no reliable estimate exists. Show only one indicator per operation.

Prevent accidental dismissal of a busy modal while preserving explicit cancellation where supported. Restore appropriate controls and focus when the operation finishes, fails or is cancelled. Preserve both themes, narrow-screen usability and reduced-motion preferences.

## UI design skill

Update the existing `ui-design` skill's Progress indicators section to make navigation safety the primary selection criterion. Explicitly document when modal progress is mandatory, when inline and lightweight indicators are appropriate, and how to transition from submission to confirmed background execution. Include reusable implementation references and guidance for accessibility, duplicate prevention and cleanup.

## Verification and exclusions

Update existing progress tests that currently expect non-blocking behavior for unsafe submissions or inline category discovery. Verify affected workflows in a browser, including slow submissions, successful completion, errors and interrupted responses.

Preserve existing background execution capabilities. The separate YOLO warning correction is excluded.