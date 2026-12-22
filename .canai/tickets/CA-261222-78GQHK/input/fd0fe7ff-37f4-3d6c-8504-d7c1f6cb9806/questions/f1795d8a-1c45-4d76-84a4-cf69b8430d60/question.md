Operation INSTALL_CODEBASE_MEMORY · CODEBASE_MEMORY
Install Codebase Memory 0.13.0 for the current user.
Source https://github.com/DeusData/codebase-memory-mcp/releases/download/v0.13.0/codebase-memory-mcp-windows-amd64.zip
SHA-256 8b73424bf60e94f74ab8a87476d69f999c6285400ef9e3e42cf391e7ad5f5f1e
Verify archive, installed bytes and executable version. PATH and agents unchanged.
Target C:\Users\pette\canai-cbm-0.13.0\codebase-memory-mcp.exe
Access Current user. No elevation.
File identity 8b73424bf60e94f74ab8a87476d69f999c6285400ef9e3e42cf391e7ad5f5f1e

Inspection
All five approvals failed before installation. Three Canai launches occurred during the latest 15-minute 44-second approval wait. Restarts discard in-memory approvals, explaining the repeated failures. The Windows AMD64 destination and installation directory remain absent, outside Git, with no linked ancestors. The [official release assets](https://github.com/DeusData/codebase-memory-mcp/releases/expanded_assets/v0.13.0) confirm identical pinned checksums for the standard and UI archives. [Release documentation](https://github.com/DeusData/codebase-memory-mcp/blob/v0.13.0/README.md) confirms embedded CBM Lens. Board indexing is disabled. Write permissions remain unconfirmed.

Expected effects
Install codebase-memory-mcp 0.13.0 with embedded CBM Lens at C:\Users\pette\canai-cbm-0.13.0\codebase-memory-mcp.exe for the Canai server account. Requires download, directory creation, file write and execution permissions without elevation. Leave PATH, agent settings, indexing and repository files unchanged.

Verification
Obtain fresh approval after pending deployments finish and a worker is available for immediate execution. Keep the same Canai instance running through approval validation and execution within one hour. Recheck the destination and refuse replacement. Require archive SHA-256 8b73424bf60e94f74ab8a87476d69f999c6285400ef9e3e42cf391e7ad5f5f1e. Compare staged and installed bytes with the extracted executable. Require the staged version check to succeed within 15 seconds and identify exactly version 0.13.0. Confirm executable permissions and unchanged indexing and agent settings. Read-only inspection completed. Installation and executable verification remain pending.