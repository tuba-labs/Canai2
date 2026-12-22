Operation INSTALL_CODEBASE_MEMORY · CODEBASE_MEMORY
Install Codebase Memory 0.13.0 for the current user.
Source https://github.com/DeusData/codebase-memory-mcp/releases/download/v0.13.0/codebase-memory-mcp-windows-amd64.zip
SHA-256 8b73424bf60e94f74ab8a87476d69f999c6285400ef9e3e42cf391e7ad5f5f1e
Verify archive, installed bytes and executable version. PATH and agents unchanged.
Target C:\Users\pette\canai-cbm-0.13.0\codebase-memory-mcp.exe
Access Current user. No elevation.
File identity 8b73424bf60e94f74ab8a87476d69f999c6285400ef9e3e42cf391e7ad5f5f1e

Inspection
All three attempts stopped before installation. The latest exceeded the one-hour approval window by 10 minutes 45 seconds. The earlier two failed within that window for unresolved reasons. The destination and installation directory remain absent, outside Git, with no linked ancestors. The [official Windows AMD64 archives](https://github.com/DeusData/codebase-memory-mcp/releases/expanded_assets/v0.13.0) share Canai’s pinned SHA-256. The [release documentation](https://github.com/DeusData/codebase-memory-mcp/blob/v0.13.0/README.md) confirms embedded CBM Lens. Board indexing defaults to disabled. Write permissions could not be independently confirmed.

Expected effects
Install codebase-memory-mcp 0.13.0 with embedded CBM Lens at C:\Users\pette\canai-cbm-0.13.0\codebase-memory-mcp.exe for the Canai server account. Requires download, directory creation, file write and execution permissions without elevation. Leave PATH, agent settings, indexing and repository files unchanged.

Verification
Seek fresh approval when a worker is available. Require the same running Canai instance to validate the single-use approval against the unchanged ticket and plan within one hour. Recheck the destination and refuse replacement. Require archive SHA-256 8b73424bf60e94f74ab8a87476d69f999c6285400ef9e3e42cf391e7ad5f5f1e. Compare staged and installed bytes with the extracted executable. Require the staged version check to exit successfully within 15 seconds and identify exactly version 0.13.0. Confirm the installed file is executable and indexing remains disabled. Only read-only inspection completed. Installation and executable verification remain pending.