Operation INSTALL_CODEBASE_MEMORY · CODEBASE_MEMORY
Install Codebase Memory 0.13.0 for the current user.
Source https://github.com/DeusData/codebase-memory-mcp/releases/download/v0.13.0/codebase-memory-mcp-windows-amd64.zip
SHA-256 8b73424bf60e94f74ab8a87476d69f999c6285400ef9e3e42cf391e7ad5f5f1e
Verify archive, installed bytes and executable version. PATH and agents unchanged.
Target C:\Users\pette\canai-cbm-0.13.0\codebase-memory-mcp.exe
Access Current user. No elevation.
File identity 8b73424bf60e94f74ab8a87476d69f999c6285400ef9e3e42cf391e7ad5f5f1e

Inspection
The Windows AMD64 target and its installation directory are absent, outside Git, with no linked ancestors. The [official release](https://github.com/DeusData/codebase-memory-mcp/releases/tag/v0.13.0) lists identical SHA-256 checksums for the standard and CBM Lens Windows ZIPs, matching Canai's pin. Board indexing defaults to disabled. Write permissions could not be independently confirmed.

Expected effects
Install codebase-memory-mcp 0.13.0 with embedded CBM Lens at C:\Users\pette\canai-cbm-0.13.0\codebase-memory-mcp.exe using the Canai server account without elevation. Requires download, directory creation, file write and execution permissions. Leave PATH, agent settings, indexing configuration and repository files unchanged.

Verification
Recheck the destination before installation and refuse replacement. Require archive SHA-256 8b73424bf60e94f74ab8a87476d69f999c6285400ef9e3e42cf391e7ad5f5f1e. Compare staged and installed bytes against the extracted executable. Require --version to exit successfully within 15 seconds and identify exactly version 0.13.0. Confirm the installed file is executable and indexing remains disabled. Only read-only inspection was performed. Download, installation and executable checks remain pending approval.