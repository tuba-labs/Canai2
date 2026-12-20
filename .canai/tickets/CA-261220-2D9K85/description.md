## Purpose

Give users a best-effort recovery action when a ticket is blocked by a technical problem. Users should be able to ask Canai to investigate the cause, attempt a safe repair, verify the outcome and resume work without having to diagnose Git or workflow internals themselves.

## User experience

Offer a clearly labelled **Fix it for me** button for eligible technical blockers in Needs input. Explain that it starts one AI-assisted repair attempt and may consume agent tokens. Retain existing Retry, Refresh from testing, Rework and read-only advice actions where applicable.

Show when recovery is queued and running. On success, explain what was repaired and resume the appropriate workflow step automatically. On failure, return the ticket to Needs input with a concise account of what was attempted, what remains unresolved and the available next steps.

## Recovery workflow

Give the agent the current blocker, relevant diagnostics, ticket requirements, prior exchanges, attempted recovery history and workspace context. Allow it to investigate and repair problems within the ticket's authorized scope, including eligible checkout, merge, build and execution failures.

Use existing workflow operations where appropriate. Keep the read-only advice workflow separate. Validate recovery requests against the current ticket version and blocker, enforce exclusive worker ownership and prevent duplicate execution. Persist the recovery exchange, result and verification evidence in ticket history using the existing credential-free prompt and execution conventions.

Require independent workflow and Git checks before resuming. An agent claiming success is insufficient. Limit each click to one recovery attempt and prevent recursive repair loops. Preserve existing work and recovery evidence when an attempt fails or is interrupted.

## Boundaries

Do not answer interview questions, make product decisions, approve manual tests or releases, bypass dependency checks, discard user changes, perform destructive cleanup or modify unrelated tickets. Keep testing and deployment branches protected by the normal workflow. When safe recovery requires additional authority or a human decision, explain the requirement and stop.

## Design decisions to resolve

Define which technical blocker types support repair, how the recovery engine is selected and how the permitted repair operations are enforced. Use the existing agent, prompt, diagnostic and workflow infrastructure wherever practical.