## Accepted dream findings

Add a dedicated **Dreaming · Accepted findings** section to the development blog, separate from ticket articles and existing automatic approval records. Give each finding a permanent page at `dream-<review-uuid>.html`.

### Review and publication

- With blog publishing enabled, show an editable public summary before **Accept and publish**, alongside **Accept privately**. Explain that subscribed channels receive the same summary. Preserve explicit removal confirmation.
- Publish the approved wording, decision date, action and knowledge type. Keep evidence, citations, previous content and internal reasoning private.
- Extend `DreamDecisions`, `DreamJournal` and `DreamLog` to persist the publication choice and generate one immutable entry after successful acceptance. Recover interrupted decisions without duplicate publication. Include Deep Dream findings. Preserve existing automatic records and leave historical private decisions private.
- Extend `BlogRenderer`, `GitHubPagesPublisher`, the Git asset allowlist and both website builders. Preserve existing anchors, ticket previews and website customizations. Include revision metadata for deployment checks. Document the required build updates for existing sites.

### Notifications

Add an unchecked **Accepted dream findings** subscription under public blog announcements, supporting app defaults and board overrides independently of ticket excitement filters.

After confirmed publication, record a replayable announcement keyed by board and review UUID. Reuse the notification queue, deployment checks and provider adapters to deliver one summary and permanent link per subscribed destination. Keep retries independent of knowledge acceptance.

### Verification

Exercise manual and Deep Dream acceptance, private acceptance, disabled publishing, rejection, stale decisions and restart recovery. Verify public output excludes private fields. Test standalone and integrated builds, legacy links, delayed deployment, subscription changes and delivery deduplication. Check review, settings and public pages in desktop and narrow browsers.

Design only. No files changed or tests run.