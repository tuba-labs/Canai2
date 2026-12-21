## Objective

Reduce unnecessary restarts and interruptions by batching changes to the testing branch into scheduled deployments. Allow users to deploy immediately when they want to test new functionality.

The independent agent service already allows managed Codex executions to survive application replacement. Make this capability clearer and reuse the existing safe deployment mechanism.

## Scheduled deployments

Add application-wide deployment settings under **App settings → Board defaults → Scheduling**.

- Allow automatic test deployments to be enabled or disabled.
- Provide a configurable interval in whole minutes, defaulting to 10 minutes. Validate and persist the setting.
- Apply schedule changes without requiring an application restart.
- At each interval, check the configured remote testing branch against the revision currently deployed.
- Skip the build and restart entirely when the deployed revision is already current.
- When new commits are available, deploy the latest revision, batching all changes since the previous deployment.

Use one schedule for the managed Canai installation, since replacing the application affects all boards. Ensure standby and retiring instances cannot independently trigger deployments.

Replace immediate deployment through the Begin manual test hook for this installation. Preserve unrelated stage hooks and provide a clear migration path for existing installations using the deployment hook. Avoid triggering both immediate and scheduled deployments for the same changes.

## Manual deployment

Add a visible **Deploy now** button to the Manual test lane toolbar on the board associated with the managed testing deployment.

- Make it available independently of ticket selection and the automatic deployment schedule.
- Start deployment of the latest testing revision immediately, bypassing the interval.
- Keep the action separate from Release Candidate, Approve and Statistics.
- Provide feedback when deployment is requested, already underway, completed or unsuccessful.
- Prevent duplicate deployments from repeated clicks or overlapping scheduled checks.

The action must not approve tickets, change test responses or initiate a release candidate. Clearly communicate when managed deployment is unavailable.

## Restart behaviour

Rename **Drain current work** to **Restart as soon as safe** under Board settings → General → Scheduling. Preserve the existing stored value, default and behaviour. Retain **Drain all work** as the alternative.

Update the explanatory text to clarify that eligible managed Codex executions continue across application replacement. Interactive operations, application-owned mutations and other work requiring local completion must still finish safely. Queued work resumes on the replacement instance.

Do not introduce a third restart policy or bypass a board configured to drain all work.

## Deployment safety

Reuse the existing Windows deployment launcher, deployment lock, standby preparation, branch advancement checks, agent service, ownership transfer and rollback mechanisms. Keep deployment asynchronous so the application never waits for its own replacement inside an active request.

Distinguish successful deployment from successful queue submission. Preserve accurate Manual test deployment evidence when replacing the immediate hook, including coverage of multiple tickets by one deployment.

Keep intentional agent-service upgrades, full shutdown and release candidate deployment outside the scheduled restart mechanism. Preserve existing standalone operation.

Follow the ui-design skill for settings and board controls. Update deployment documentation, including installation, migration and troubleshooting.

## Design question

Decide whether Deploy now should allow an intentional redeployment of an unchanged revision. Scheduled checks must always skip unchanged revisions.