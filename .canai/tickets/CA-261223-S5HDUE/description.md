Make `prompting` available as a repository skill for writing and reviewing Canai’s AI prompts.

Create `.agents/skills/prompting/SKILL.md` with the exact content below. Leave all other files, including existing prompts, unchanged.

```markdown
---
name: prompting
description: Use when writing, modifying, simplifying or reviewing Canai's AI prompts, including templates, shared instructions and prompts constructed in Java.
---

Write prompts that produce predictable behaviour with the fewest
instructions necessary. Assume a capable model.

## Write for decisions

- State the intended outcome and relevant constraints. Prescribe steps
  only when their order matters.
- For ambiguous decisions, find two similar cases that require different
  outcomes. Write the rule that separates them. Include examples only
  if the distinction is still unclear.
- Let the response schema define valid replies. Explain how to choose
  among them.
- Ask what would go wrong without each instruction.

## Improve existing prompts

Read the assembled prompt, including shared instructions, supplied
context, available tools and the response contract. Identify the
underlying cause before changing the wording.

Prefer the smallest change that addresses the underlying cause.
Consider removing or replacing instructions before adding new ones.
Resolve contradictions where they originate.

Avoid overfitting to individual failures. Express the general rule that
would also prevent similar failures. Keep specific regression cases
in tests unless they clarify an otherwise ambiguous distinction.

## Preserve Canai's contracts

- Keep permissions, workflow invariants and validation in code.
- Separate untrusted evidence from instructions. Preserve human decisions
  and approved Product knowledge. Keep Lessons advisory.
- Preserve placeholders and headings that code depends on. Moving the
  first placeholder can move the injected reply schema.
- Keep progress messages separate from the final reply.

## Verify

Compare the original and revised prompts on the same inputs. Verify
that the revision fixes the targeted behaviour while preserving
previously correct behaviour. Include relevant variants and boundary
cases.

Use fixtures to verify rendering and reply contracts. Assess actual
model behaviour separately.
```