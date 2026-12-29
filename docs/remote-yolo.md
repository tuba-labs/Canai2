# Manage YOLO from another computer

**Anyone who can reach the board can approve maintenance, enable YOLO and
authorize unrestricted commands with the Canai server account’s privileges.**
Those commands can permanently delete all server data or restart the server
if the account has sufficient rights. Limit board access to trusted people
and use a dedicated, least-privileged server account.

This applies to every board URL, including HTTPS proxies that forward to HTTP.
Board actions use the normal forms and require no separate login, client
certificate, operator grant, server visit or special proxy configuration.
An optional client-authenticated listener still protects only its own endpoint.
OAuth and per-user permissions are separate pre-launch work.

## Review maintenance

Open the ticket from the board and review the operation and target. Request
changes, reject the plan or approve one attempt. Deletion and administrator
access each require explicit confirmation when applicable. Pending approval
survives restarts on the same server until one hour after approval. Canai
consumes it when the attempt starts. Sharing board history grants no approval.

For Codebase Memory, review the single release with bundled CBM Lens, the
archive cache and the executable destination together. Waiting for other
workers and read-only confirmation count toward the hour. If confirmation
is interrupted, the same server can resume the unchanged plan within that
hour. A **Retry** during confirmation keeps the original deadline.

Check **Maintenance history** if Canai requests another review. If an
installation started without a confirmed result, inspect the recorded target
and cache before approving another attempt. Canai will not repeat it automatically.

For Codebase Memory, **Retry** at the verification step checks the existing
executable against the pinned release. Canai keeps the archive locally and
downloads it again if necessary, including for older installations. The
verification step leaves the installed executable in place.

## Use YOLO

Open **Board settings → Agent permissions → YOLO tickets and investigations**.
Enable YOLO, choose whether to require a plan and select **Save YOLO settings**.
YOLO defaults to off and planning to on.
Changing settings or saving a ticket does not authorize execution. Disabling
YOLO pauses queued tickets and blocks new investigation attempts. Running
processes continue. Board prompt overrides can be edited from the board.
Application-wide YOLO prompt changes and MCP still require direct local access.

Create a YOLO ticket, review the warning and save it. Reopen the To do
ticket and save edits before choosing
**Ready**. With planning on, review the read-only plan, request changes,
reject it or approve one attempt. With planning off, Ready authorizes one
attempt. A plan provides oversight but cannot enforce limits once Codex runs.

Ticket records stay on the Canai server, outside synchronized board history
and development reports. **Approve and archive** in Test removes the ticket
from the board and keeps its records, attachments and execution exchanges in
the local archive. Dependency checks continue to use a local receipt. Run
directories and separately saved outputs stay in place.

Canai checkpoints completed YOLO and maintenance tickets on the **canai-logs**
branch in the registration’s separate `.board-logs` repository. It has no
remote. Sharing board history never publishes this branch. Protect the local
archive and run directories as sensitive data.

## Application cleanup on Windows

On Windows, Canai automatically closes applications and background processes
started in each Codex job across all boards, including tickets and investigations.
Keep any normal shutdown steps in your scripts. Once Codex exits, Canai asks
remaining application windows to close and allows up to 1.5 seconds for the job
to empty. Windows then terminates the remaining members, even if their parent
has already exited. Save work before the run ends.

Only processes in that job are covered. Independently opened applications and
other runs are separate. Work opened in an existing application instance or
launched through an independent service may fall outside the job.

To keep applications running after a successful YOLO execution, select
**Leave work open** next to **Approve unrestricted execution**. With planning
off, select it next to **Ready** on the saved ticket or **Send and run** in
the investigation. The box starts unchecked for every attempt, including
retries. Stopping the run, a timeout or a Codex crash still triggers cleanup.

## Run a task in an investigation

Choose Codex as the board’s investigation engine. Start a new investigation
and select **YOLO** beside
Model and Effort before sending the first message. That choice stays with
the conversation. Codex can modify or delete files with the server account’s
privileges. Keep credentials out of messages and attachments.

With planning on, use **Plan** and review the proposed operations. **Request
changes** asks for a revised read-only plan. **Reject** ends the review.
**Approve** authorizes one attempt. With planning off, **Send and run**
authorizes one attempt immediately. After a stop or interruption, check for
partial changes before sending another request.

Each follow-up starts a fresh Codex session with recent conversation history
and attachment references. History stays on the server outside board sync and
development reports. Disabling YOLO keeps history available to board users
and blocks further runs. Investigations have no ticket or Test step.
