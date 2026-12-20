Make **Install with Codex** capable of completing the entire local Matrix dependency installation without requiring a Matrix connection or manual dependency setup.

The current installer restricts Codex to a temporary workspace, a small set of download hosts and a fixed installation procedure. It assumes Node.js and npm are already usable. It also discards most diagnostic information, leaving users with a generic installation failure. The reported installation failed even though Node.js and npm were present on the machine. The exact cause remains unknown.

### Installation workflow

- Make **Install with Codex** available in the Matrix destination settings before connecting or entering credentials. Retain access to it when connection detects missing dependencies.
- Give Codex sufficient filesystem, network and command execution permissions to inspect the installation environment, download dependencies, install them, diagnose failures and retry corrective actions independently.
- Detect a compatible Node.js 24+ installation and usable npm. Install missing or incompatible prerequisites when necessary. Prefer a Canai-managed installation to avoid disrupting existing system installations.
- Install the supported Matrix encryption SDK and matching native binary. Preserve the existing release integrity checks and independently verify that Canai can load the installed dependencies.
- Ensure every Matrix operation uses the resolved Node.js runtime, including after restarting Canai.
- Keep installation shared across boards and preserve the existing protection against concurrent installation attempts.

### Permissions and boundaries

Review the dedicated Codex installation sandbox and maintenance prompt together. Remove restrictions that unnecessarily prevent dependency installation and troubleshooting. Allow access to the official distribution sources and installation locations required to complete the work.

Codex only needs to prepare the local runtime. Keep Matrix credentials, saved sessions, encryption keys and board data outside its scope. Installation must never sign into Matrix, contact the configured homeserver, join rooms, send messages or modify notification destinations. Connecting remains a separate user action.

### Progress and recovery

Show meaningful installation stages and progress. Replace the restrictive one-word failure reporting with sanitized diagnostics that identify the failed operation and explain any remaining corrective action. Allow retry after failure. Preserve previously working dependencies if a replacement fails verification.

Update the Matrix setup documentation and cover the installation workflow with offline fixtures and relevant integration checks.

### Exclusions

Leave Matrix authentication, room membership, encryption policy, device trust and notification delivery behavior unchanged. Do not install a Matrix homeserver or require a Matrix account to install local dependencies.