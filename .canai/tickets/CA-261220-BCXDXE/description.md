The board repeatedly displays “Ticket refresh delayed. Showing the last available data. Retrying automatically.” during deployments that wait for running tickets to finish. Observed deployments have spent several minutes in this state.

BoardTicketMaintenance currently requires a background permit for all maintenance jobs. RestartAdmission stops issuing those permits when restart preparation begins. Consequently, active ticket reconciliation stops and TicketCache marks the display stale after 30 seconds, even when ticket storage is healthy.

Allow active and archived ticket reconciliation to continue at their existing intervals while the current instance is preparing for a managed restart. Keep the refresh operations tracked so that the final handover can stop admitting new scans and wait for existing scans to finish before releasing ownership. Ensure continued refreshes cannot indefinitely delay restart preparation.

Keep existing restrictions on new ticket workers, dependency verification, Git synchronization and other background jobs. Preserve the existing restart notices, cache freshness thresholds and warnings for genuine reconciliation failures. Do not suppress the warning or artificially reset freshness timestamps.

Cover the interaction between restart admission, scheduled reconciliation and cache freshness with deterministic automated regression tests. Preserve standalone shutdown and deployment recovery behavior.