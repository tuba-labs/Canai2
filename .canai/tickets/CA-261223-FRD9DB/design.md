## Guidance
Use consistent wording across all five prompts.

- Product knowledge captures durable product behaviour, requirements and their rationale. Distinguish observed behaviour from confirmed intent.
- Lessons capture concrete, reusable engineering discoveries, techniques and pitfalls. They remain advisory.
- Skip generic advice, incidental implementation choices and ticket summaries. Never generalize a specific decision into a broader requirement without supporting evidence. Suggest nothing when neither kind qualifies.

## Changes
- Update `BoardPromptService.REQUEST` so initial and resumed investigations receive the guidance whenever save requests are permitted.
- Revise the existing Board knowledge sections in `implementation.md` and `implementation-resume.md`, preserving review and publication instructions.
- Update the common guidance in `dreaming.md` and align `DeepDreamDbo.prompt()` with it. Preserve regression handling, selected discovery kinds and human review.
- Clarify the three descriptions in `KnowledgeTool` to distinguish approved product behaviour and requirements from advisory engineering Lessons.

Keep response schemas, permissions, approval decisions, overrides and knowledge workflows unchanged.

## Verification
Extend `InvestigationPromptTest`, `BoardPromptServiceTest`, `DreamWorkflowTest` and `KnowledgeToolsTest` to check rendered guidance and MCP descriptions. Cover initial and resumed conversations, private investigations, disabled knowledge and empty proposals. Retain existing contract tests.

Use the redundant Title removal as a regression example. That decision alone supplies no evidence for a universal persistence requirement.

Design only. No files changed or tests run.