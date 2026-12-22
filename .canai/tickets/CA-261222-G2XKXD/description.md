## Background

Maintenance ticket CA-261222-78GQHK is waiting for approval to install Codebase Memory. Canai currently requires the user to open the application directly on the server to approve maintenance. Remote YOLO management also requires a client certificate and a server-issued board authorization, making it impractical to enable through ordinary Board settings.

The current deployment is used by one person. Until a user rights system is introduced before launch, everyone who can access a board should be able to manage maintenance approvals, YOLO tickets and YOLO investigations through the ordinary Canai interface.

This decision intentionally supersedes the previous requirement for separate remote YOLO authorization and local-only maintenance approval.

## Maintenance

Allow users to approve maintenance plans remotely through the existing ticket review interface, including plans already awaiting approval. Preserve the existing options to request changes and reject plans.

Keep operation validation, target verification, explicit confirmation of destructive operations and administrator privileges, approval expiration and single-attempt authorization.

## YOLO

Allow everyone with board access to enable and disable YOLO, configure the planning requirement and manage board-specific YOLO prompts without visiting the server, installing a client certificate or obtaining a separate operator grant.

Cover the complete YOLO ticket lifecycle, including registration, editing, attachments, Ready, plan review, execution approval, feedback, testing and acceptance. Include YOLO investigations, their history, attachments, live updates, messages and plan decisions.

Keep YOLO disabled by default and preserve the existing planning defaults. Enabling YOLO or creating a ticket must never authorize execution by itself. Preserve single-attempt execution authorization and the existing behaviour when YOLO is disabled.

## Interface and safeguards

Update Board settings, ticket registration, ticket details, investigations, Agent permissions and related error messages to remove obsolete instructions about local access and client certificates. Preserve prominent warnings explaining unrestricted execution with the server account's privileges, including possible permanent data deletion and server restart.

Keep existing session and form-token validation, stale submission protection, and safeguards against cross-origin requests. Preserve server-side execution and existing storage, synchronization and reporting rules.

Keep access decisions sufficiently isolated for the future user rights system to replace the temporary policy. Anyone with board access will be able to authorize unrestricted server operations during this interim period.

## Exclusions

- Do not implement user accounts, roles or individual permissions in this ticket.
- Keep existing MCP access restrictions and application-wide YOLO prompt restrictions unchanged.
- Leave ordinary ticket execution permissions and read-only investigations unchanged.
- Do not change ticket retention or archival behaviour.
- Do not install Codebase Memory or approve any existing operation as part of this implementation.

## Verification

Update existing authorization tests to reflect the confirmed policy. Cover ordinary remote requests without client certificates or operator grants, retained execution safeguards and unrelated access restrictions. Verify the affected interfaces in a browser and use test doubles for unrestricted execution and destructive operations.