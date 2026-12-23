Serve `get_board_problems` from a per-board cache so investigations avoid the observed two-minute scan.

- Use the existing board cache scheduling pattern to discover Problems in the background, even without lookups or notification subscriptions.
- Add a Problems refresh interval under **Board settings → Cache lifetimes**. Use the existing whole-seconds control and support 5 minutes (300 seconds) and 10 minutes (600 seconds).
- Serve the latest completed results while a refresh runs. Keep unavailable checks distinct from a clean board.
- Preserve ticket visibility, private diagnostic filtering and pagination. Leave manual integrity checks and progress reporting unchanged.

**Open questions**
- Should the default refresh interval be 5 or 10 minutes?