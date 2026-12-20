## Purpose

Make Board settings → Notifications the natural place to configure board-specific notification destinations. Matrix, Discord and Slack already support the same subscription model and delivery queue. Improve discoverability and consistency without creating duplicate subscription implementations.

## Board settings

Present provider selection and the selected provider's connection settings together near the beginning of the destination editor. Follow the repository's settings UI design with aligned labels and controls, compact sections and descriptions next to the relevant fields.

Clearly distinguish board destinations, inherited app defaults and board overrides. Show the provider, delivery state and latest test result for each destination. Keep existing app defaults and the ability to restore inheritance.

Use a common subscription section for first publication, approval, rejection, resubmission, confirmed withdrawal, needs human input, ready for manual testing, execution failure or invalid reply, ticket closure, investigation answer, new board problem and stage hook failure.

Keep public blog announcements separate from private operational alerts. Explain that private alerts contain board and workflow identifiers. Preserve the optional Canai URL and independent selections for each destination.

Retain the existing Discord and Slack channel ID and bot token inputs. Keep credentials outside Git and prevent saved credentials from appearing in the editor. Show only the selected provider's fields and clear unsaved secrets when switching providers.

Preserve Send test while delivery is disabled, provider-specific validation, delivery receipts, retry behavior and threaded blog updates. Keep Simulation available for offline testing.