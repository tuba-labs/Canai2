# Development blog

In **Board settings → Development blog**, enable **Publish on GitHub Pages** for
a registered GitHub project. Both checkboxes default to off. The registration
stores these choices locally, bound to the repository URL. A cloned source
checkout cannot enable public publishing.

Reserve `gh-pages` for this blog. The configured Git identity needs permission
to create and update that branch. Canai creates an independent history on first
publication. In the repository's Pages settings, select branch deployment from
the root of `gh-pages`. Canai leaves host configuration to the repository owner.
Events use the default GitHub Pages URL. Custom domains are outside this version.

## What becomes public

Verified changes enter the blog at manual testing. Each ticket keeps its URL
and original publication date. Posts include the ticket ID, title, public
implementation report, supplied screenshots and active test goals. Treat
those fields and the visible pixels of screenshots as public before enabling
publication. Canai excludes ticket descriptions, prompts, tester identities,
comments, feedback attachments and the implementation summary. It cannot
identify confidential information someone includes in a public field.

The optional details page shows priority, creation date, status and measured
agent times. Each article keeps its first publication choice through
corrections and retests.

The latest goal results are expanded. Open an earlier dated update to review
the previous results. Missing responses and responses for outdated goal text
count as **Not tested**. A failed goal shows **Rejected**. All active goals
must pass for **Approved**. Ready for history and archival are separate
updates. A confirmed revert shows **Withdrawn** and the replacement ticket ID
if supplied when requesting the revert. Canai never creates a replacement.

## Delivery and recovery

Canai records changes locally while publishing is enabled. Every five seconds
a background task checks for new work. It combines closely spaced changes in
one push and retains their separate dated entries. Publication uses saved
implementation replies and testing evidence without new model requests.
Legacy implementations without a report have no article.

Turning publishing off stops capture and delivery. Existing pages and public
Git history remain available. Turning it back on resumes queued deliveries.
There is no automatic backfill of work completed while disabled.

Keep the registration's `blog-settings.yml` and `.blog-*` directory with the
runtime backup. They contain publication choices, dated evidence, delivery
receipts and the isolated site repository. After a delivery failure, check the
application log, repository access and branch state. Delivery retries after
one minute. An unexpected remote head stops publication until the local
publishing history and remote are reconciled. Preserve both histories.
A confirmed branch update emits a Spring `ReportPublished` event. The hosting
service may still be building the site when that event arrives.
