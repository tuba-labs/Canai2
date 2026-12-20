## Purpose

Give users one place to configure how their board publishes development updates and distributes announcements. GitHub Pages publishes the development blog, while Matrix, Discord and Slack distribute announcements and private operational alerts.

## Board settings

Rename the board-level Notifications page to **Publishing & notifications**. Move the existing Development blog controls from the general Board settings form into this page. Update navigation, contextual links and documentation consistently.

Organize the page into clearly separated sections for development blog publishing and notification destinations. Follow the settings UI design skill with compact sections, aligned labels and controls, consistent spacing and contextual help.

## Development blog

Retain the existing Publish on GitHub Pages and Include ticket details and timing in blog posts controls. Explain which information becomes public, the dedicated gh-pages branch requirement and the effect of disabling publication.

Keep publishing explicitly opt-in for each board. Preserve repository-bound local settings, existing configuration, GitHub repository validation and protection against conflicting testing or deployment branches. Publishing must never be enabled through inherited application defaults or a cloned checkout.

## Notification destinations

Preserve the existing destination editor, provider-specific connection settings, application defaults, board overrides, subscriptions and Send test functionality.

Show a clear contextual warning when public blog announcements are selected or inherited while development blog publishing is disabled. Explain how to enable publishing on the same page. Allow users to retain these subscriptions without enabling publication automatically. Private operational alerts must remain independently configurable and functional.

## Persistence and architecture

Give publishing settings and notification destinations independent save actions. Preserve unrelated board settings when saving publishing preferences. Ensure subsequent saves of the general Board settings form cannot reset publishing preferences because their controls have moved.

Retain the existing publishing and notification implementations. The report publisher creates permanent articles and emits ReportPublished after confirmed publication. Notification delivery waits for the published revision to become available before distributing announcements. Preserve existing retry, recovery, deduplication and reply behavior.

Keep credentials and private configuration outside Git. Preserve existing manually configured destinations and application-level notification settings.

## Scope

This change unifies configuration and improves discoverability. Exclude new publishing providers, changes to article generation, changes to authentication mechanisms and redesign of the delivery infrastructure. GitHub Pages remains a report publisher with its own publication lifecycle.