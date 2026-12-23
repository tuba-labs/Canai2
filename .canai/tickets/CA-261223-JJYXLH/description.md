## Problem

Installing Codebase Memory through the Maintenance ticket workflow can require repeated approvals for the same installation, causing substantial delays.

The investigated installation received six approvals. Five attempts returned to planning before installation started. The actual installation took approximately seven seconds. Four unsuccessful attempts occurred within the existing one-hour approval window.

The current installer uses a single verified distribution containing Codebase Memory and CBM Lens. Maintenance approvals are held in memory, expire after one hour and are consumed before execution confirmation. Missing, expired and consumed approvals currently produce the same failure message, so the exact cause of each unsuccessful attempt remains uncertain.

## Requested behaviour

Inspect the complete installation requirements before requesting permission. Present all required packages, dependencies, versions, trusted sources, installation destinations and privileges together in one reviewable plan.

A single approval must authorize the complete reviewed installation. Prevent repeated approval requests for an unchanged installation while it waits for execution. Once execution becomes possible, continue automatically through installation and verification.

Investigate the approval lifecycle, including queue delays, worker availability, application restarts and interruptions before installation begins. Distinguish these failure causes in the recorded evidence so unnecessary approval cycles can be diagnosed and prevented.

## Constraints

Keep authorization specific to the reviewed operation and machine. Preserve explicit human approval, checksum and executable verification, protection against replay and coordination with conflicting workers. Changes to the approved packages, destinations or required privileges must require renewed approval. Interrupted operations with uncertain effects must be inspected before retrying.

Keep the existing human acceptance step after verification. Leave agent configuration and automatic indexing unchanged. Scope this work to the Codebase Memory installation workflow.

## Open questions

- Should an unused approval survive a Canai restart on the same server when the reviewed installation remains unchanged?
- How should the existing one-hour approval validity limit apply when an approved installation is still waiting for an available worker?