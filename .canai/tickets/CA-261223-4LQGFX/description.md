## Purpose

Make it easy to reuse common ticket configurations, particularly combinations of knowledge categories, while keeping ordinary ticket creation simple.

## Template management

Provide a separate editor for creating, naming, editing and deleting reusable ticket templates. Users must be able to create their first template when none exist.

Place an initially unchecked inclusion checkbox immediately before each configurable ticket field. Checking it enables the field and includes its value in the template. For example, the user can enable the implementation engine field and select its harness, model and effort.

Support partial templates, including templates containing only categories. Cover ticket type, title, description, testable goals, priority, card color, categories, branch suffix, engines, execution options and applicable type-specific fields. Distinguish omitted fields from explicitly selected false values.

## Ordinary ticket creation

Use a shared **Create Ticket** split button everywhere ordinary ticket creation is offered, including the To do lane and board fallback action.

- The primary action always opens ordinary ticket creation.
- Show the dropdown only when templates exist. No feature enablement setting is required.
- Selecting a template opens the existing ticket editor with included fields prefilled and editable. Omitted fields use current board defaults.
- Keep the ordinary ticket editor visually unchanged. Apply template values once when opening the draft, preserving subsequent user edits.

## Investigation drafting

Offer optional template selection in the existing **Create tickets** dialog before drafting. Support single tickets, breakdowns and automatic registration. Keep investigation expertise independent of template selection.

Use the selected template as the minimum requirements for every generated draft. AI may adapt titles, descriptions and testable goals to the individual work, while retaining every template requirement and goal. Merge template categories with AI-selected categories without duplicates. AI may add categories, requirements and goals. Preserve the selected configuration through interviews, review, registration and resumed batches.

When a template specifies a ticket type, use that type. Otherwise let AI suggest a suitable type independently for each draft, including when no template is selected. Support Implementation, Micro implementation, Maintenance and board-enabled YOLO.

Extend the investigation prompts, validated reply contracts, draft review, registration and recovery paths to carry the selected type and its applicable fields. Preserve compatibility with existing saved investigations and proposals.

## Workflow safeguards

Retain existing ticket-type validation, engine restrictions, Micro implementation safeguards and Maintenance approval requirements. Ordinary investigation interviews must support discussing and drafting YOLO work when enabled on the board. Preserve unrestricted-access warnings and explicit human authorization, including during automatic registration. Template selection, AI suggestions, bulk readiness and automatic creation plan approval must never authorize YOLO execution. Existing YOLO investigation conversations remain unable to create tickets.

## Open questions

- Where should users access template management and create their first template while the dropdown is hidden?
- How should templates handle attachments, embedded attachment references and existing-ticket prerequisites?
- How should unavailable engines or removed categories be presented when applying an existing template?
- When an automatic batch contains a YOLO draft, should registration pause for individual review or create an unready ticket awaiting separate human review?