## Background

Canai currently rejects remote changes to YOLO settings and execution approvals, even when the user can access the rest of the board. The browser incorrectly reports these rejections as a changed session.

Allow users to manage the complete YOLO workflow from another computer while keeping execution and persistent YOLO data on the Canai server.

## Remote management

Support authenticated remote access to enabling and disabling YOLO, changing the planning requirement, creating and editing tickets, marking them Ready, reviewing plans, approving execution, requesting changes, rejecting plans and accepting completed work.

Preserve existing session validation, explicit execution authorization, single-attempt approvals and planning safeguards. Keep unrestricted execution exclusive to authorized YOLO tasks. Preserve the existing local-only restrictions for unrelated features, including maintenance approvals and MCP access.

Distinguish authorization failures from expired sessions and provide an accurate explanation when an action is unavailable.

## Warning during ticket creation

Replace the existing understated YOLO creation note with a prominent warning directly below the ticket type selector. Show it immediately when YOLO is selected, before registration.

Suggested wording:

**Warning — unrestricted server access**

YOLO tickets allow Codex to execute commands on the Canai server without a sandbox or routine permission prompts. Codex can perform any operation permitted by the server account. If instructed, it could permanently delete everything on the server or restart it, provided the account has sufficient privileges. Only create YOLO tickets for tasks you understand and trust.

Make clear that planning provides human oversight but cannot technically restrict an authorized execution. Update Board settings, ticket details and the Agent permissions page to describe remote operation and server privileges consistently.

## Privacy and existing behaviour

Keep YOLO settings, tickets, attachments, execution history and authorization on the Canai host. Preserve exclusion from synchronized board history and public reporting. Human acceptance in Test must continue to delete the local ticket and execution records while retaining the dependency identifiers and separately saved outputs.

## Design question

Determine how remote users will authenticate and receive permission to control YOLO. The existing form token alone does not establish user identity. Resolve this during design without granting unrestricted execution to everyone who can reach the board.