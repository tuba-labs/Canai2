Extend the existing `ui-design` skill with a reusable section on progress indicators. The repository already requires this skill for all UI changes, making it the appropriate place to establish consistent conventions.

## Guidelines

- Use the lightweight global progress indicator for ordinary foreground requests.
- Use an inline green progress bar with an accessible label and descriptive status message for longer-running, user-initiated operations.
- Follow the existing native progress bar appearance used by AI rewrite and investigations.
- Use indeterminate progress with a fixed status message when meaningful progress estimates are unavailable. Display percentages only when supported by genuine progress data.
- Show only one progress indicator for each operation.
- Clear progress and restore applicable controls when an operation completes or fails.
- Preserve responsive layouts, accessibility and existing theme conventions.

Reference existing implementations so future UI work can reuse established patterns. Keep the guidance concise and consistent with the rest of the skill.

## Scope

Extend the existing skill without creating a separate progress bar skill. Leave application behaviour and existing views unchanged.