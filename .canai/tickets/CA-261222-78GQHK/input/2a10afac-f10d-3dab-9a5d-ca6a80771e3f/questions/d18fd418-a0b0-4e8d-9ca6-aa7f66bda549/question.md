Operation INSTALL_CODEBASE_MEMORY · CODEBASE_MEMORY
Install Codebase Memory 0.13.0 for the current user.
Source https://github.com/DeusData/codebase-memory-mcp/releases/download/v0.13.0/codebase-memory-mcp-windows-amd64.zip
SHA-256 8b73424bf60e94f74ab8a87476d69f999c6285400ef9e3e42cf391e7ad5f5f1e
Verify archive, installed bytes and executable version. PATH and agents unchanged.
Target C:\Users\pette\canai-cbm-0.13.0\codebase-memory-mcp.exe
Access Current user. No elevation.
File identity 8b73424bf60e94f74ab8a87476d69f999c6285400ef9e3e42cf391e7ad5f5f1e

Inspection
The previous attempt stopped because its approval was unavailable. No installation started. The Windows AMD64 target and installation directory remain absent, outside Git, with no linked ancestors. The [official release assets](https://github.com/DeusData/codebase-memory-mcp/releases/expanded_assets/v0.13.0) match Canai’s pinned ZIP checksum. The [release documentation](https://github.com/DeusData/codebase-memory-mcp/blob/v0.13.0/README.md) confirms embedded CBM Lens. Write permissions remain unconfirmed.

Expected effects
After fresh approval, install codebase-memory-mcp 0.13.0 with CBM Lens at C:\Users\pette\canai-cbm-0.13.0\codebase-memory-mcp.exe for the Canai server account. Requires download, directory creation, file write and execution permissions without elevation. Leave PATH, agent settings, indexing and repository files unchanged.

Verification
Recheck the destination and refuse replacement. Require ZIP SHA-256 8b73424bf60e94f74ab8a87476d69f999c6285400ef9e3e42cf391e7ad5f5f1e. Compare staged and installed bytes against the extracted executable. Require the staged version check to exit successfully within 15 seconds and identify exactly version 0.13.0. Confirm the installed file is executable and indexing remains unchanged. Read-only inspection completed. Installation and executable verification await fresh approval.