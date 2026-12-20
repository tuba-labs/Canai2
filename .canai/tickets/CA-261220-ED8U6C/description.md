## Problem

Canai repeatedly blocks legitimate development because dependency verification attempts to determine whether earlier implementations still exist by replaying their original Git changes against newer revisions.

A dependency establishes execution order and ensures that required work is available when subsequent development begins. Subsequent tickets must be free to modify, replace, relocate or delete code introduced by their prerequisites.

CA-261220-BXHW8H was blocked after moving an exception class. The recovery mechanism introduced by CA-261220-BGLASN allowed that implementation to proceed, but CA-261220-ULE5HE subsequently became stuck when intentionally removing obsolete Matrix runtime code.

At testing revision `1359be2`, ULE5HE has completed implementation at `a746fb6` and remains in MERGING without a recorded merge target. All five verified prerequisite commits are ancestors of its starting revision, completed implementation and current testing revision. The content comparison is preventing legitimate progress.

## Simplify dependency verification

Remove prerequisite content replay entirely. Remove GitDependencyChange, GitRelocation and the associated file comparison, declaration matching, ambiguity classification and approval logic that become unnecessary.

Use verified Git commit ancestry and existing ticket lifecycle evidence to establish dependency eligibility. Once the required verified revision is present in the relevant Git history, subsequent content changes must have no effect on dependency eligibility.

Apply these semantics consistently during scheduling, claiming work, checkout preparation, resume, retry, merge preparation, publication and board reporting. Remove redundant content verification and associated Git operations from background scans.

Preserve dependency ordering, direct and transitive relationships, cycle prevention, verified testing checkpoints, stale checkout detection and safe refresh behavior. Continue blocking missing prerequisites, absent required commits, explicitly reverted or canceled tickets, failed manual tests, unavailable Git history and invalid dependency records. Preserve existing maintenance dependency semantics.

An external revert that retains the original verified commit in Git history may go undetected by ancestry checks. This is an accepted trade-off. Do not introduce replacement heuristics to detect semantic reversions.

## Remove obsolete recovery controls

Remove the dependency-specific Approve changes and continue and Return to implementation workflows introduced for ambiguous content comparisons, including their active review forms, submission handlers and scheduling dependencies.

Preserve existing review records and historical evidence. Ensure previously approved tickets and correction attempts already in progress remain readable and recoverable after upgrading. Preserve unrelated interview, retry, repair, rework and cancellation controls. Use the ui-design skill for affected views.

## Recover existing tickets

Automatically reconsider tickets already blocked by the removed verification when the scheduler next evaluates them. Preserve their implementation commits, workspaces, prompt exchanges, reports and workflow history.

In particular, ULE5HE must be able to continue its ordinary merge from `a746fb6`, accounting for intervening changes on testing, without repeating implementation, recreating the ticket or manually editing board data.

## Scope and verification

Preserve ordinary Git merge verification, conflict handling, publication safeguards, release requirements and manual testing. Do not introduce force merge, force push or a general dependency bypass. Changes to maintenance concurrency, deployment branch requirements, merge worker capacity, report validation and knowledge publication are separate concerns and outside this ticket.

Update existing regression tests that require detection of content-only external rollbacks. Add isolated Git fixtures and workflow scenarios reproducing both Matrix incidents, including the dependent ticket completing its own implementation and reaching manual testing. Verify affected board and ticket views and retain coverage for genuine missing prerequisites and stale checkouts.