## Purpose

Guide users from connecting a repository to having a board ready for development. Currently, a successful checkout opens the board, where missing branches can prevent tickets from starting. An empty category catalog also prevents automatic ticket classification from helping with the first tickets.

Provide one reusable wizard for new and existing boards.

## Step 1 — Connect repository

Reuse the existing Add board flow, including repository access, validation, checkout progress and error handling. Continue to branch configuration after a successful connection.

Allow users to open the connected board and finish setup later. Preserve the existing behavior that keeps Ready tickets queued when required branches are unavailable.

## Step 2 — Configure Git branches

Let users select existing remote branches or explicitly create missing ones. Suggest `test` for testing and `rc` for deployment.

Explain each role beside its control.

- **Testing branch** — new ticket work starts here and verified implementations are integrated here for manual testing.
- **Deployment branch** — starting a release advances this branch to the selected tested commit.

When only `main` exists, offer to create `test` and `rc` from `main`. Show the source branch and starting commit before requesting confirmation. Support creating either missing branch independently.

Use existing Git access and branch validation rules. Require distinct valid branch names, verify remote availability and never overwrite an existing branch. Explain permission failures and allow recovery without repeating checkout. Creating branches must leave the source branch unchanged.

## Step 3 — Optional Deep Dream

Provide four discovery checkboxes with concise explanations directly beneath their controls.

- **Categories** — identify functional areas of the project that can organize tickets and knowledge.
- **Product knowledge** — discover facts about existing product behavior and requirements.
- **Category instructions** — identify guidance for AI working within particular project areas.
- **Lessons** — identify reusable engineering, testing and maintenance practices.

Use a single **Finish wizard** button. With no discovery options selected, finish setup without invoking an agent. Otherwise, start background discovery for the selected scope and allow the user to continue using the board. Explain that discovery consumes agent allowance.

Deep Dream must support initial repository discovery even when the board has no completed tickets or existing knowledge. Examine the selected testing revision, relevant source, documentation and tests. Provide evidence for findings and distinguish observed implementation behavior from confirmed product intent.

Reuse the existing Dreaming execution and review infrastructure where appropriate. Preserve ordinary scheduled and on-demand Dreaming, existing knowledge safeguards and the ability to start an investigation from a pending finding. Avoid duplicate runs from repeated submission and preserve existing knowledge when rerunning discovery.

## Resume and rerun

Add **Run setup wizard** under Board settings → General. Recognize the existing checkout, prefill saved branch selections and allow users to revisit setup without reconnecting. Preserve unrelated board settings. Rerunning the wizard must not automatically recreate branches or start discovery.

Follow the existing settings design and keep setup usable on narrow screens.

## Open questions

1. When Categories is unchecked, should discovery use existing categories where available? On a board without categories, should selecting another discovery option also select Categories with an explanation, or should users assign categories manually during review? Existing knowledge findings and category instructions require categories.
2. Should all Deep Dream discoveries require explicit human approval, or should eligible findings follow the board's existing automatic Dreaming approval setting?