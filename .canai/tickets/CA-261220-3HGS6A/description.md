## Purpose

Keep the board's shared category catalog coherent as Product knowledge and Lessons accumulate. Equivalent categories can fragment the context supplied to AI agents, causing relevant knowledge and instructions to be missed. The existing `prompt` and `prompts` categories illustrate this problem.

## Discovery

Provide an on-demand action in the Knowledge interface to discover equivalent categories. Make the same discovery capability available to Dreaming without requiring Dreaming to be enabled for manual use.

Use AI to identify spelling variations, singular and plural forms, abbreviations and synonymous names. Consider the associated knowledge, Lessons, instructions and ticket usage when assessing equivalence. Reuse the existing category normalization rules.

Only recommend categories with equivalent meaning. Keep related categories with distinct purposes separate to avoid unnecessarily broad agent context and increased token consumption.

## Review and consolidation

For each proposal, recommend a surviving category and explain the reasoning. Show the affected Product knowledge, Lessons, ticket associations and category instructions before approval. Allow the user to select the surviving category, approve the merge or reject the proposal.

Require explicit human approval for category merges, including proposals discovered during Dreaming. Where both categories have different instructions, require the user to resolve the resulting instructions before applying the merge.

Remember rejected proposals and suppress repeated suggestions until materially relevant evidence changes.

## Persistence and compatibility

- Consolidate category assignments across Product knowledge, Lessons and ticket associations. Preserve entry identities, content, provenance and historical references.
- Preserve the single-category rule for knowledge entries and Lessons. Deduplicate ticket associations while retaining unrelated selections.
- Retain retired category names as aliases so existing references continue to resolve and future submissions cannot recreate equivalent categories under retired names.
- Ensure category selection, knowledge lookup, prompt rendering and integrity checks consistently recognize the surviving category.
- Preserve historical prompt exchanges and immutable knowledge snapshots. Validate current revisions before applying a reviewed merge and make interrupted operations recoverable.

## Scope and design considerations

Keep automatic ticket classification, Dreaming scheduling and consolidation of individual knowledge entries outside this scope. Maintain the existing category matching behaviour for newly proposed names.

Determine how to identify materially changed evidence for rejected proposals and how to preserve historical ticket associations while resolving retired names consistently.