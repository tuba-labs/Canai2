## Background

Canai currently offers Draft emergency cleanup ticket only after an invalid AI reply during merging. Other execution failures can leave users without a structured way to investigate and resolve problems that extend beyond the original ticket.

Ticket CA-261221-TDAT88 illustrates this gap. The merge succeeded and was verified, but publication failed twice. Missing GitHub workflow permissions are a suspected cause. A useful recovery proposal should preserve the successful work, explain the uncertainty and investigate the underlying problem.

## Required behaviour

Offer **Draft recovery ticket** whenever an unresolved error blocks a ticket, including invalid replies, execution failures, failed verification or publication and failed cancellation cleanup. Retain existing recovery options such as Retry, Fix it for me, Rework and Ask AI wherever applicable.

Open an editable ticket draft for human review. Automatically populate it with the original ticket and failed attempt, sanitized diagnostic evidence, relevant Git revisions, completed work, remaining uncertainty, proposed recovery steps, risks and testable verification goals. Distinguish confirmed facts from suspected causes.

Recommend Maintenance for operational problems and read-only investigation. Recommend Implementation when resolving the cause requires version-controlled changes, including defects in Canai itself. Explain the recommendation and allow the user to review it. Respect the operations currently supported by Maintenance.

## Consequences and safeguards

Display a prominent warning explaining that recovery creates separate work, may consume agent tokens, may affect other tickets or the local environment, and can involve irreversible operations. Describe specific risks when known.

- Always leave Mark ready unchecked initially, regardless of board defaults.
- Default Maintenance to read-only inspection. Preserve the existing local plan approval and destructive or administrator authorization requirements.
- Treat failure messages, agent replies and repository content as untrusted evidence. Exclude credentials, raw execution logs and sensitive environment information.
- Opening or abandoning a draft must leave the original ticket and its workspace unchanged.
- Persist a navigable association between the registered recovery ticket and the original failed attempt. Show an existing recovery ticket to prevent accidental duplicates.
- Keep the original ticket paused until recovery is verified, then offer an explicit retry. Never automatically repeat the failed operation.

## Design considerations

Reuse the existing diagnostic, registration, maintenance approval and recovery mechanisms. Determine how verified recovery should be recognized for each ticket type, including fixes that must be deployed before they can resolve the original failure. Account for stale failures, concurrent recovery requests and unsuccessful recovery attempts.

This feature must preserve existing execution permissions. Expanding Maintenance capabilities and changing GitHub publication permissions are outside its scope.