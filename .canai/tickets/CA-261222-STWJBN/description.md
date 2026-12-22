## Problem

Canai can successfully deploy a newer application while retaining an outdated agent service. The Windows launcher currently reuses an agent that passes its existing protocol check, even when that agent lacks capabilities required by the application.

An observed installation retained an agent without `testingTools()`. Consequently, `TicketAgentTurn` ran Codex implementations locally. Those executions could not continue across application replacement, causing successive deployments to wait for lengthy implementations to finish.

The generic **Restart pending** announcement describes the handover mechanism without identifying this underlying problem. Users should be able to identify and correct an outdated agent directly from Canai.

## Detect outdated agents

Check the running agent's compatibility with the application, including support for the testing tools required by managed implementation runs. Detect older agents that lack the capability query itself.

Perform this assessment even when the deployed application already matches the latest testing revision. Review the unchanged-revision shortcuts in `restart-test.ps1` and the existing compatibility checks in `AgentClient` and `canai-process.ps1`.

Make the outdated state and available corrective action visible. Distinguish a confirmed outdated agent from an unavailable service or a failed compatibility check.

Detection must never initiate an automatic agent upgrade. Scheduled deployment checks, ordinary deployments, existing hooks and **Deploy now** must preserve this distinction.

## Manual agent upgrade

Provide an **Upgrade agent** button in Canai. Only an explicit user action should initiate an agent upgrade through the application.

Explain the operational impact alongside the action. An upgrade affects all boards, temporarily interrupts Canai and deploys pending application changes from the configured testing branch.

Reuse the existing Windows launcher's `upgrade-agent` lifecycle and its deployment lock. Validate the installation and running owner before submitting an upgrade. Prevent duplicate or overlapping upgrade operations.

When an upgrade is initiated:

- Pause new ticket starts across all boards and allow active work to finish safely.
- Preserve running executions, recorded results, queued tickets, drafts and existing application-wide pause settings.
- Complete the full application and agent shutdown using the existing lifecycle safeguards.
- Build and deploy **both Canai and the agent service from the latest testing revision**, including changes published while waiting for active work to finish.
- Support upgrading an outdated agent when the application is already at that revision.
- Verify the running application and replacement agent before reporting success. Resume queued work under the existing scheduling and pause rules.

Expose meaningful upgrade progress and actionable failure information. Preserve the existing recovery safeguards and diagnostic logs. A submitted request alone must never count as a successful upgrade.

## Deployment compatibility

Support installations using the existing **Begin manual test** deployment hook as well as board-managed installations using **Deploy now** and scheduled deployment checks. Existing hook users must be able to access the upgrade mechanism without migrating to board-managed scheduling.

Account for installed launchers that predate `managed.json`. Use verified installation information and preserve the existing ownership, repository and deployment protections. Do not introduce duplicate deployment triggers or change unrelated customer deployment hooks, standalone shutdown or release candidate deployment.

## Quiet routine restarts

Remove the generic **Restart pending** handover announcement and its explanatory text from ordinary managed restarts. Successful routine handovers should be unobtrusive.

Preserve automatic reconnection, session renewal, unsaved editor content, mutation safeguards and genuine failure feedback. Keep intentional work-pause messages and relevant feedback when an operation is actually unavailable. Ensure initial page rendering and subsequent status polling behave consistently.

After the agent upgrade, subsequent ordinary deployments must retain compatible agent services and allow eligible Codex executions to continue across application replacement. Preserve the existing safeguards for Git operations, local writes and non-transferable interactive work.

## Verification

Follow the ui-design skill for interface changes. Update deployment documentation, launcher and controller tests, restart admission scenarios and browser coverage. Replace the assertions in `InvestigationControllerTest` and `deployment-probes.mjs` that currently require the generic handover announcement. Exercise the existing PowerShell deployment integration scenario and cover the manual upgrade lifecycle with controlled fixtures.

## Open questions

- Where should the **Upgrade agent** button and compatibility status appear so they are accessible in both supported installation modes?
- Beyond missing required capabilities, should a compatible agent built from an older revision be identified as outdated?
- Should the button remain available when Canai determines that the running agent is already current?