# Test inventory for CA-261224-XW3JGG

The audit starts at `718f1025`. Counts cover every declaration in each named file.
A Java method includes all its parameter rows. The 231 automated classes contain
1,393 JUnit methods (102 parameterized) and two ArchUnit rules. The 19 manual
classes contain 75 methods (three parameterized). The 31 Node files register
132 tests including the investigation parent and nine children, the five approval
variants and both devlog files. Parameterized rows expand at execution time.
The inventory includes the suite's method-level tags.

## Reconciliation and equivalent checks

Compare the baseline to `d6fa83db` and then to the integrated test edits.
All baseline Java method names survive except
`mergesWithoutGuessingFromHistoryWhenEvidenceIsUnusable`, already split upstream.
`rejectsUnusableMergeEvidence` checks legacy, superseded, missing, invalid, failed
and question replies against the real selector. `mergesWithoutGuessingFromSupersededEvidence`
keeps the disk workflow, source, null evidence, prompt inclusion and exclusion,
TEST transition, verification and publication assertions. The sequential workflow
saves 101 of 102 items, reopens, corrects item 2 and finishes with 103 commits.

The upstream `CreationOrderFixture.checkThousandTickets` keeps counts before
each batch, final status, receipts, last-page links, distinct titles, engine
choices and flags. The memory store checks the Trees input at registration.
The 26-ticket case checks the actual category and links to 1 and 25 after
reopening. It compares the allocated ID before and after retry and requires
26 tickets, 26 receipts and no pending batch. To exercise all 1,000 on disk
run `./mvnw -Pmanual-integration '-Dtest=CreationLedgerScaleIT#thousandTicketsOnDisk' test`.

Other upstream additions stay in their own suites. ControlledHarnessTest,
OfflineTestingSessionTest, MemoryTicketsTest, OfflineGitTest and browser-transport
exercise the shared doubles. RestartNoticeTest and AgentMcpRelayTest exercise
restart and live tools. WorkspaceTransferIT retains real transfer and stall
behavior. GitTransferTest advances a monotonic clock through five minutes
of progress. The [Windows launcher checks](windows-deployment.md#windows-measurement)
reserve the slow client and full recovery sequence for an explicit extreme run. New cases in existing classes stay with their original owners,
including delivery reconciliation, promotion recovery, sequential registration,
board settings, checkout cleanup and Git ancestry. The only additional Java
test method in this change against the target is the validation split in item 8.

For the remaining Java edits, follow each assertion in the same method unless
its replacement is called out below. The named commits include both sides.
Pending work formerly inferred from a short timeout is checked after observing
the blocked operation, with bounded waits for progress. In item 25 the second
scan is held by the test after taking both tasks out of the queue. In item 4
`remoteMaintenanceReview` checks the read-only scope and goal text formerly
seeded through a second registration request. In item 11 all twelve invalid
combinations still assert 400 and the matching cache error, with the active
tab rendered for both distinct errors. In item 12 the previous empty and
single-product model expectations become exact filter results. In item 52
the captured writer replaces log reads for the same RPC presence and counts.
The only removed Node registration is the enclosing group in item 53.

## Verification and timing

The historical verification took 50m53s with two errors. The combined
`./mvnw verify` at `b327d0e6` took 12m00s through integration and stopped
on one class teardown error before Checkstyle. Both runs had errors.
Changes in fixtures, case counts, warmup and host load preclude a controlled
speedup estimate. Earlier retries overwrote some reports.

| Scope | Historical seconds | Combined seconds | Notes |
| --- | ---: | ---: | --- |
| BoardTicketEngineTest | 1326 | 62.73 | 223 passed including sequential resume in 0.671 s and six evidence rows in 0.013–0.023 s each |
| InvestigationControllerTest | 478 | 21.76 | 108 cases passed, then temporary runtime deletion failed. After closing the context, the focused rerun passed 108 and teardown in 50.32 s |
| CreationLedgerTest | 353 | 24.74 | 11 passed including the 26-ticket disk case in 12.666 s |
| TicketRegistrationControllerTest | 184 | 16.88 | 85 passed |
| 1,000 tickets on disk | 337.3 | — | Now manual. The explicit run passed in 258.536 s |
| 1,000 tickets in memory | — | 0.786 | Same 40 batches with a different storage boundary |

The four engine fixture checks before and after moving incidental files into
memory took 21.039 → 0.962 s for plan acceptance, 4.472 → 0.473 s for stale
privileges, 1.790 → 0.120 s for changed text and 2.157 → 1.892 s for conflicting
workers. The rerun selected only those four cases, changing JVM warmup.

The unit phase reported 946 passes and two symlink assumption skips. Integration
reported 768 passes and the teardown error. Class times sum to 241.151 s and
394.293 s respectively, including setup. These sums are not suite wall times.
The unit sum exceeds the ten-second guideline. No separate historical phase
totals are available. The integration report for InvestigationPromotionTest
replaced the eight unit cases in its XML. The console preserved both totals.
The focused controller rerun and Checkstyle passed at `5f432e80` with zero
violations. No second combined run was made.

Other visible Java cases above five seconds were the architecture scan,
publication recovery, app defaults, ticket history, cache intervals and report
evidence. Node passed 9 submission cases in 0.374 s, 4 browser cases in 6.159 s
and 13 devlog cases in 56.003 s. The catalog case took 2.957 ms and the five
Git cases took 9.75–13.49 s each. No comparable Node baseline is available.
These figures are advisory. No duration threshold affects the verdict.

## Changed tests in execution order

The count is from the baseline. Each commit identifies the exact fixture, method
and assertion changes. Method names below identify edits inside Java tests against
the integrated testing target. Other methods keep their existing actions and
assertions, using the revised shared setup where applicable. Keep native cases
for reopen, interference, actual process, transport and rendered behavior.

### 1. BoardTicketEngineTest (163) · `724e03ad`

Run all six evidence variants through MergeVerification without worker setup. Keep persisted merge, recovery and 101-item resume with correction. Use native source or runtime only for host paths.

- `healthResumesPinnedBatchesAndPublishesOnlySelectedFixes`
- `maintenanceRequiresReviewedPlanAndHumanAcceptanceBeforeUnblocking`
- `codebaseApprovalWaitsForAnExclusiveWorker`
- `maintenanceBlocksConflictingWorkersAcrossBoards`
- `maintenanceRejectsStalePrivilegesAndGenericInterviewAnswers`
- `maintenanceCannotUseAnApprovalForChangedTicketText`
- `savesTheQuestionAndSessionEvenWhenLocalOwnershipCannotBeWritten`
- `onlySuccessfulManualTestHooksRecordTheVerifiedPublication`
- `rejectsUnusableMergeEvidence`
- `importsOnlyReferencedScreenshotsWithTheVerifiedImplementation`
- `reportsOnlyLiveWorkersAsImplementationSlotsChangeHands`
- `sharesWriteSlotsAcrossDesignAndImplementationAsTheLimitChanges`
- `offersIdleTimeOnlyAfterWorkersExitAndBeforeRestartPreparation`
- `queuedWorkNeverBypassesPauseOrStandaloneShutdown`
- `preparationLeavesQueuedWorkForTheReplacementAgentService`
- `implementationFinishingInTheGapAdvancesOnceWithItsOriginalUsageAndReport`
- `handoverAdoptsBothBoardsBeforeSchedulingAndCollectsAnEarlyReply`
- `repairRecreatesAMissingMergeCheckoutAndQueuesNormalVerification`
- `buildRepairRequiresIndependentSuccessfulCheckBeforeRework`
- `candidateRegressionTestsCombinedSourceAndFreezesRejectedEvidence`
- `ule5heResumesTheSavedImplementationAgainstAdvancedTesting`
- `resumesAnExistingCorrectionWithFeedbackAndItsOwnMergeDirectory`

### 2. InvestigationControllerTest (98) · `fbc1af97`

Seed completed conversations for interview and template rules. Observe room completion and turn state while keeping real requests, rendering and cancellation.
The first accepted multipart message, read-only access and finished exchange
remain covered by `retriesInvalidAssessmentAndDraftsAfterASingleTicketInterview`.
After integration, `5f432e80` closes the Spring context after the class to stop
the metrics sampler before JUnit removes the temporary runtime.

- `sequentialDiscovery`
- `capturesPickedContextOnceAndScopesPassageReads`
- `savesOnlyOnFirstAcceptedMessage`
- `stopEndsTheInterviewAndRestoresChat`
- `reviewedTemplateAndEditOnlyExtendSharedInstructions`
- `countsSubmittedRoundsAcrossRetryReopenAndTicketResume`
- `otherRequiresTheMatchingCommentAndForwardsItToTheInterview`
- `totalsOnlyTheCurrentInterviewOnBoardAndInSnapshot`
- `endingInterviewRestoresChatWithoutDrafting`
- `rejectsConcurrentMessagesAndRetriesTheSameTurn`
- `isolatesConcurrentDiscussionsAndClosesOutstandingReceipts`
- `automaticPlanAuthorizesOnlyItsOwnBatchAndKeepsChatIndependent`
- `featureTemplateUsesPerDraftValuesWithoutPlaceholderInterview`
- `singleYoloTemplateNeverGrantsPermission`
- `fillsTemplatePerViewWithoutAPlaceholderInterview`
- `editsAutomaticBatchBeforeRegistration`
- `stoppingDuringEditingLeavesTheUnreviewedBatchUnregistered`
- `retriesSavedBatchAfterFailureAndInterruptionOnlyWhenEnabled`
- `limitsTheApprovedAgentAcrossCallsAndConcurrentLastSlot`
- `checksLinksVersionsAndLifecycleAndStopsFurtherAdmission`

### 3. CreationLedgerTest (10) · `bdc8577c`

Register 40 batches in memory. Exercise the same loop on disk manually and verify a lost registration reply during disk recovery at ticket 26.

- `thousandTicketsInFortyBatchesWithNoReviewGraph`
- `recoversAcrossThePageBoundaryWithoutRepeatingEitherBatch`

### 4. TicketRegistrationControllerTest (77) · `8624e887`

Issue real session tokens directly where the initial GET was setup. Combine identical GETs and seed maintenance verification directly. Keep registration binding and rendering.

- `fillsTemplateOnceBeforeEditingAndKeepsSavedPatterns`
- `sequentialRowsKeepOrderAndSeparateAttemptHistory`
- `remoteMaintenanceReview`
- `maintenanceAcceptanceRequiresCurrentPassingGoals`
- `appliesBoardDefaultsOnlyToNewFormsAndKeepsTicketChoices`
- `rejectsAReferenceWithoutItsAttachment`
- `rejectsUnknownEnginesAndCategories`
- `preservesTheDraftWhenInputIsInvalid`
- `startsAFreshFormWhenRegisteringAnother`
- `preservesTheDraftWhenStorageIsUnavailable`

### 5. TicketAdviceServiceTest (10) · `10dc3ddd`

Use memory-backed tickets for advice decisions. Keep native source, ownership and the reopen workflow.

- `forksOnceAndResumesOnlyTheAdviceAcrossReopen`
- `neverResendsUnknownAttemptsOrResumesAnUnvalidatedThread`

### 6. BoardPromptServiceTest (18) · `6cd888de`

Select memory storage before template setup. Keep native override and migration boundaries.

- `givesDraftsReusableCandidatesAndAllocatesTheFinalIdAtRegistration`
- `archivesOnlyAfterTheClaimedCleanupReturnsACompleteResult`

### 7. TicketRecoveriesTest (5) · `a094e5e4`

Seed failures in memory for eligibility, cancellation and draft invalidation. Keep concurrent and restart cases on disk.

- `testedImplementationNeedsPassingGoalsAndCurrentEnvironmentConfirmation`
- `canceledRecoveryAllowsOnlyADeliberatelyReviewedReplacement`
- `retryInvalidatesOpenDraft`

### 8. FileTicketInputTest (11) · `c631a8bc`

Split invalid answers and unchanged state from the typed round trip. Keep definition, option and resume assertions after native reopen.

- `rejectsInvalidTypedAnswersWithoutPartialWrites`
- `validatesTypedAnswersBeforeResumingAndReopensTheSameOptions`
- `rejectsPartialUnknownBlankAndStaleSubmissionsWithoutChangingAnyAnswers`

### 9. CategoryConsolidationTest (14) · `e40b7de1`

Register linked tickets directly and observe lock contention. Keep active, archived, interruption and approval checks.

- `directMergeKeepsRunningTicketAndDestinationSettings`
- `investigationMergeUsesReviewedLinksDuringAnOpenRead`
- `approvesOnceDuringOpenReadAndMovesBothLinks`
- `overlappingApprovalCannotOverwriteTheFirstDecision`
- `persistsLinksAndEntriesThroughChainedMerges`
- `rejectsStaleAndInvalidDecisionsBeforeAnyMutation`
- `replaysInterruptedApprovalAfterSurvivorWasWritten`

### 10. ReportDeliveryTest (19) · `055dea94`

Advance the clock to retry eligibility and observe publication and drain events. Preserve actual receipts and handover.

- `captureWakesPublishingAndBothAnnouncementPartsWhileTicketStillRuns`
- `cutoffWaitsForPushAndWatermarkButLeavesLaterArticlesForNextOwner`
- `replacementChecksPersistedBlogRetryBeforeResuming`
- `publishesDuringPreparationAndPersistsTheReceiptBeforeHandover`

### 11. BoardSettingsControllerTest (44) · `8f9fb5bd`

Share the rendered settings response. Check invalid cache fields through the MVC model and render both error paths.

- `savesCacheIntervalsIndependently`

### 12. MemoryControllerTest (27) · `e6d27f75`

Run repeated search terms through KnowledgeFilter with the same products. Retain controller binding and rendered search.

- `reviewsIndividualProposalsInlineAndRetainsTheHistoryAfterArchive`
- `editsLegacySummaryAndKeepsLinksAndReviewLabels`
- `preservesAnEditedResultWhenTheQueueAdvances`

### 13. TicketAdviceControllerTest (6) · `e3fc58c1`

Join the pending turn after controlled completion. Preserve HTTP progress, error and persisted conversation assertions.

- `keepsReadOnlyMessagesSeparateAndRestoresMarkdownAndProgress`
- `interruptedAndFailedMessagesNeedAnExplicitNewRequest`

### 14. CanaiApplicationTest (10) · `909b383e`

Supply deterministic availability for tool combinations. Keep actual Spring discovery and configuration.

- `discoversPathTools`
- `opensFirstBoardSetupWithDefaultRuntimeDirectory`
- `showsSetupUntilGitAndAHarnessAreAvailable`
- `reportsBlockedBoardStorageAndRecoversAfterRepair`
- `showsInstalledHarnessQuotaInUsageTooltip`
- `opensTheMarkdownEditorAndRendersPreviewRequests`

### 15. UiDemoApplicationTest (7) · `ed193275`

Use the in-memory board registration fixture for demo startup. Keep Spring wiring and demo data assertions.

- `startsWithAnAnsweredInterviewAndItsPendingFollowUp`

### 16. MatrixRoomTest (21) · `634c56e1`

Skip encrypted account provisioning for plain rooms and forbid key requests there. Keep encrypted room coverage.

- `plainRoomShowsCaptionAndUsesJustTextWhenThereIsNoMedia`
- `screenshotLinksReplaceAnUnavailableOrRefusedPreview`
- `plainRequiresIndependentStateMissBeforeEachPost`
- `missingRequiresAnExplicitMatrixMissOrMatchingRedaction`
- `recoversConfirmedReplyAfterCrashBeforeQueueSaveWithoutInspectingParent`
- `rateLimitSurvivesRestartAcrossRoomsAndHonorsBothHints`
- `freshRefusalAllowsParentRecheckAndReflectedCredentialsCannotBecomeReceipts`

### 17. DreamWorkflowTest (16) · `51bdc455`

Use memory-backed files for decision workflows. Keep native durability cases and check all review outcomes.

- `learnsAcrossTicketsWithoutIndividualProposalsAndRecoversAfterCatalogWrite`
- `keepsRemovalsAndRegressionsProtectedAndRejectsStaleDecisions`
- `restoresOnlyApprovedWordingAcrossCatalogAndLogInterruptions`
- `automaticallyConsolidatesLessonsAndUpdatesAProductInPlace`
- `coversNewAndChangedFilesOnceWithoutTickets`
- `resumesDiscoveryWithCategoriesAndReportsAllFindingsTogether`
- `rejectsOnlyRemainingSuggestionsInTheSelectedRun`
- `mergesMovesAndResolvesInstructionConflictsExplicitly`
- `keepsDistinctFindingsWithIdenticalSummariesAcrossAllModes`

### 18. OperationalDeliveryTest (7) · `1b3dffd7`

Move incidental tickets to memory. Reload delivery receipts on disk in restart cases.

- `observesOnlyNewRoundsAcrossEditsReopeningAndRestart`
- `onlyCompletedChatTurnsNotifyEvenAfterRetryAndArchive`

### 19. AdviceOwnershipTest (4) · `02fc4f40`

Keep ownership receipts local and use memory for supporting ticket history.

- `anImportedWorkflowSessionCannotForkAnotherTicketsThread`
- `editedAdviceHistoryCannotResumeWorkflowOrOtherQuestions`

### 20. InvestigationPromptTest (7) · `f5972197`

Build prompt inputs in memory except where the checkout itself is exercised.

- `distinguishesOrderedWorkFromIndependentTicketsOnlyWhenStagingIsAvailable`
- `keepsSaveCriteriaOnFollowUpsEvenWhenCategoryGuidanceIsReused`
- `disabledKnowledgeRetiresOldGuidanceAndPreservesCategoryInstructions`
- `uncertainChangesCannotBeReusedOrLeftActive`
- `retriesReloadTheSameCategoriesWithCurrentInstructions`

### 21. TicketRewriteControllerTest (11) · `d0488618`

Observe response flush and control harness completion. Keep live stream, timeout, error and cancellation assertions.

- `ignoresLateIndependentEditAfterRegistration`
- `flushesUpdatesBeforeCompletionAndKeepsConcurrentRewritesSeparate`
- `endsDraftStreamsWithOneSafeErrorForInvalidRepliesFailuresAndTimeouts`

### 22. UsageYearTest (1) · `ec8bb628`

Feed completed hours directly to year aggregation and reject unintended scans.

- `nightlyCatchUpAndFullYearWithoutReadingPromptLines`

### 23. BoardSynchronizationTest (5) · `7c26f467`

Drive synchronization with offline history. Verify checkpoint, both advances and synchronization against actual heads.

- `waitingCheckpointSeesOnlyTheCompletedCategoryMerge`
- `waitingCheckpointSkipsFailedRemovalAndSeesTheCompleteRetry`
- `publishesBothIndexesAfterIncomingAdvance`
- `retriesFailedCatalogRebuildBeforeCheckpointWithoutAnotherAdvance`

### 24. ManualTestHookCoverageTest (2) · `d21c86ee`

Use an offline commit graph and memory files for ancestry. Keep failure and retry against the same commits.

- `managedReceiptCoversMultipleMergesButNotLaterTicketsOrQueuedHooks`
- `retriesUnknownAncestryAndRequiresTheCurrentBranchAndVerifiedMerge`

### 25. BoardTicketMaintenanceTest (7) · `f74542f4`

Control maintenance time and hold both scan tasks separately. Verify pending work and admission before releasing scans in either order.

- `refreshesActiveAndArchivedTicketsWhileAWorkerDelaysPreparation`
- `finalRequestWaitsForEitherOutstandingScan`
- `schedulesEachJobOncePerCheckoutAfterOwnershipIsAcquired`

### 26. RegressionDecisionsTest (7) · `d35453da`

Hold generation with a controlled turn. Keep read-only request, decision exclusion and revision recheck.

- `selectsOnceBeforeGenerationAndRechecksRevision`

### 27. MatrixDeliveryTest (6) · `328b4b6e`

Observe publication and sealing with futures and the receipt monitor. Verify remote IDs and pending state.

- `sendsDuringPreparationAndWaitsForMatrixTestReceiptBeforeHandover`

### 28. TicketWorkspaceCleanupTest (2) · `955c61d8`

Observe lock contention, rename and disposal. Verify the replacement workspace survives another scan.
The integration in `b327d0e6` keeps this assertion and the new workspace pool argument.

- `fixWaitsForRenameButCanProceedDuringDisposal`

### 29. InvestigationPromotionTest (8) · `81cf931b`

Use deterministic candidates and memory files for link checks. Reopen the origin and dependency index.

- `recoversRegistrationBeforeTheInvestigationReceivedItsAcknowledgement`
- `createsOnlyTheMissingChainInOrderAndStopsAtPublishedReceipts`
- `validatesAllNumbersAndPermitsRemovingAnEdgeBeforePromotion`
- `previewsLegacyLinksOnlyForMatchingPublishedOrigins`

### 30. CategoryRemovalTest (9) · `49defd54`

Seed reviewed catalog inputs directly in memory. Keep interruption and restart cases.

- `investigationDeletionChecksLinksAndRequiresAnExplicitChoice`
- `movesMergedEntriesWithoutChangingTheirIdentityOrTheDestinationSettings`
- `deletesOnlyTheReviewedEntriesAndKeepsEarlierSnapshots`
- `deletesEmptyCategoryDuringTicketRead`
- `rejectsChangedContentsAndInvalidDestinationsBeforeWriting`
- `stopsInterruptedDeletionWhenAReviewedEntryChanged`
- `resumesAnInterruptedMoveWithoutMovingNewEntries`

### 31. FailureAdviceTest (3) · `0b03aa92`

Separate ticket setup from local source and failure-session receipts.

### 32. TicketConversationLookupTest (5) · `80188eef`

Use memory files for ticket and session evidence. Keep local identity and ambiguity checks.

### 33. TicketPromptContextTest (7) · `438655eb`

Use memory files for prompt composition and keep native file-dependent scenarios.

- `fullTicketUsesIndependentRecordsAndKeepsHistoricalQuestionsAndAnswers`
- `listsFilesOnceAndLinksFeedbackByOwnerWithoutCopyingPayloads`
- `calculatesCreationAndLastEditAgesAtPromptGeneration`
- `selectedScalarsReadOnlyTheRequestedTicketData`

### 34. TicketDiagnosticsTest (3) · `5bf9459e`

Derive diagnostic variants from the same evidence and keep a persisted current diagnosis.

- `distinguishesAnUnconfirmedPushFromLocalTrackingFailureAndVerification`

### 35. TicketHistoryTest (4) · `5ea1445b`

Use memory files for evidence projection. Keep native history reconstruction.

- `distinguishesVerificationTestingArchivalAndTagging`

### 36. TicketDependenciesTest (4) · `e580b88d`

Exercise cycle, self-link and deletion blockers in memory with the real dependency service.

- `identifiesIndirectCyclesAndAllActiveDependants`

### 37. TicketTimeLogTest (4) · `c6e431de`

Advance one manual clock across transitions. Reopen explicitly where the saved timeline is observed.

- `accountsForQueueAndWorkerTimeAcrossInputAndManualTesting`
- `pausesForAFailedAttemptAndQueuesAgainOnlyOnRetry`
- `excludesUnreadyGapsAndSeparatesResourceWaitsInLiveAndSavedRuns`
- `preservesExchangeAndIterationAcrossReloadAndResumesAtTheSameClockInstant`

### 38. FileGoalsTest (3) · `c3f3961c`

Use memory storage for goal decisions and keep native iteration history.

- `bothChoicesRequireTheDisplayedGoalsAndKeepExistingPasses`

### 39. CategoryCardTest (2) · `ee2d6589`

Register color inputs directly and verify category order before checking tie breaks.

- `automaticColorSkipsUncoloredLinksAndBreaksTimestampTiesByName`

### 40. InstructionControllerTest (4) · `84355d4b`

Use controlled completions for instruction responses. Assert timeout response and cancellation independently of exit.

- `cancelsTimeoutAndRejectsMalformedReplies`

### 41. BoardMcpDrainTest (9) · `bedabab0`

Observe queue positions without scheduling work. Keep the two-second guard and drain checks.

- `servesReleaseDuringBlockedCallsAndTimesOutWithoutGranting`

### 42. TicketDeletionControllerTest (8) · `ac4e7c14`

Use memory tickets for selection and blocker variants. Keep native deletion and version checks.

- `changesReadinessOnlyForCheckedCurrentTodoTickets`
- `streamsProgressForEachDistinctTodoAndReportsSkippedTickets`
- `validatesTheWholeSelectionBeforeDeletingAndReportsIndividualBlockers`
- `rechecksTheWorkerLeaseBeforeDeleting`
- `rechecksEveryTicketBranchAndKeepsTheTicketOnAnInconclusiveRead`

### 43. AgentRunsTest (6) · `7f5767d7`

Trigger expiry and cancellation separately from exit. Verify drain remains blocked and the deadline stays fixed.

- `secondHarnessSurvivesOwnerChangeAndLostAcknowledgementWithoutNativeResume`
- `onlyNewOwnerCanCancelAndOnlyOnce`
- `timeoutAndDrainWaitForShutdownAcrossHandover`
- `queuedOperationsKeepPositionAndHolderUntilRelease`

### 44. HarnessRunManagerTest (5) · `37b04343`

Observe the caller waiting for capacity instead of timing out negative reads.

- `sharesCapacityAcrossHarnessesUntilCancelledProcessesStop`
- `appliesIncreasesToWaitersAndDrainsExcessRunsAfterDecreases`

### 45. RestartAdmissionTest (7) · `f5f928ef`

Observe admission phase, detachment and waiting threads before checking pending requests.

- `upgradeReservesAllWorkerStartsAndWaitsWithoutDetaching`
- `preparesWithWritesOpenThenWaitsForTheFinalRequestAndLazyReads`
- `everyInteractiveOperationDrainsBeforeHandover`
- `onlyTheLastPermitClosesEachGate`

### 46. WorkDrainTest (1) · `f589fb38`

Synchronize at the idle monitor while a scan holds admission.

- `handoverAndStandaloneShutdownWaitForAdmittedScans`

### 47. TicketSnapshotTest (2) · `099b7761`

Observe a blocked writer before releasing the snapshot and verify both titles.

- `readersShareOneTicketAndExcludeWritersUntilTheSnapshotEnds`

### 48. TicketPublicationsTest (1) · `99a9092b`

Queue publication on the fair lock before the last review read.

- `rechecksAnAlreadyReadTicketAndNewMembershipBeforeDeciding`

### 49. AgentBoardTest (2) · `955e24b7`

Observe preparation under its monitor and check admission before and after the write.

- `admittedPublicationFinishesBeforeHandover`

### 50. CodexHarnessTest (6) · `3d3a5b09`

Control exit and measured timing while preserving actual diagnostic files and native process checks.

- `writesLiveLogsAndCompletesWithResponseAndUsage`
- `reportsTheExitCodeAndPreservesDiagnostics`

### 51. CodexQuotaTest (4) · `a81202dc`

Script account failure and quota replies. Check outbound protocol order and child cleanup.

- `retainsRateLimitsWhenAccountLookupFails`

### 52. CodexServerRunTest (14) · `1fd8b909`

Script protocol variants with real RPC streams. Inspect outgoing requests for absent or single turns and retain native fallback, streaming and shutdown.

- `neverFallsBackOrReportsUnconfirmedCompaction`
- `acknowledgementDoesNotCompleteCompactionAndCancellationTargetsItsTurn`
- `reportsMissingForkOnlyBeforeSubmission`
- `uncertainForkedTurnCannotFallBackToAnotherSubmission`
- `neverSubmitsToTheOriginalWhenForkReturnsTheSameIdentity`
- `infersMissingResumedBaselineOnlyFromTheFirstModelCall`
- `acceptsFinalTextWithoutDeltas`
- `fallsBackOnceBeforeSubmission`
- `neverResubmitsAfterFailureOrWrongThread`
- `timeoutInterruptsTheActiveTurnAndWaitsForShutdown`

### 53. investigation-post.test.mjs (10) · `90ed89b6`

Give each of nine scenarios its own session, listeners and fetches. Split the parent diagnostic assertion across the triggering cases and check privacy in each teardown. Count one accepted POST after reconnect.

### 54. restart-forms.test.mjs (4) · `0c0c4efb`

Observe request, stream, status, focus and DOM events. Keep real navigation, download, 204 and conflict responses. Use a single-tab fixture and retain virtual time for delayed indicator absence.

### 55. prepare.test.mjs (6) · `2b9fb9ab`

Pass all eight malformed inputs to the extracted production validator with a valid control. Keep real Git for divergent history, owner edits, publication and conflicts.

## Unchanged files

Each decision applies to every case and parameter row in the group.
Numbers in parentheses count declarations or Node registrations. The unchanged
MemoryControllerTest is in http. Item 12 covers http.knowledge.

### Files and saved state

Keep the fixture at the file or repository boundary. These cases depend on path resolution, parsed files, history, persisted records or cache visibility. Narrow file inputs also exercise adapter formats. A canned return would bypass that work.

- BoardAttributionTest (1)
- BoardDataImportTest (2)
- BoardMemoryManagerTest (2)
- BoardTicketManagerTest (1)
- KnowledgeCacheTest (4)
- BoardBaseServiceTest (4)
- CodebaseMemoryTest (1)
- InstructionReviewTest (12)
- AgentUpgradeTest (2)
- BoardDeploymentTest (3)
- DeploymentCommandTest (1)
- DeploymentLauncherTest (1)
- DreamMaintenanceTest (2)
- CodebaseArchiveTest (4)
- MaintenanceOperationsTest (2)
- ResourceHistoryTest (4)
- ResourceStoreTest (2)
- DiscordDeliveryTest (9)
- NotificationDeliveryTest (12)
- SlackDeliveryTest (9)
- BoardProblemAlertsTest (8)
- BotConnectionsTest (1)
- BoardPromptManagerTest (2)
- BlogReceiptsTest (1)
- VideoDeliveryTest (9)
- DeploymentLifecycleTest (1)
- WorkSettingsServiceTest (2)
- CanaiRuntimeDirectoryTest (1)
- BoardHookSettingsTest (1)
- BoardSettingsManagerTest (20)
- ManualTestHookSuccessesTest (1)
- BoardAppearanceServiceTest (2)
- AdviceThreadsTest (2)
- RepairEditsTest (2)
- TicketStageHooksTest (6)
- TestTimingHistoryTest (2)
- TokenReportTest (2)
- TestTimingSessionTest (2)
- InvestigationStoreTest (14)
- KnowledgeStatisticsTest (3)
- CategoryInstructionsTest (4)
- KnowledgeCatalogTest (4)
- LessonServiceTest (3)
- RepositoryMemoryServiceTest (6)
- RepositoryMemorySuggestionServiceTest (6)
- CategoryInstructionsPromptTest (3)
- InstructionPromptTest (1)
- TicketDraftPromptTest (2)
- SkillCatalogTest (5)
- BlockerMessagesTest (1)
- TicketClosureTest (2)
- CandidateAttachmentsTest (4)
- FileTicketsTest (10)
- TicketActivityTest (3)
- TicketIntegrityTest (6)
- TicketWithdrawalsTest (1)
- FileAttachmentsTest (4)
- FileCommentsTest (1)
- LegacyTicketInputTest (1)
- FileMemoryLinksTest (1)
- FilePromptHistoryTest (6)
- TicketDocumentTest (3)
- ReportScreenshotTest (2)
- BoardCardCacheTest (1)
- BoardStatusToolsTest (1)
- BoardTicketToolsTest (4)
- CategoryLookupTest (1)
- KnowledgeToolsTest (2)
- DraftSessionsTest (2)
- CodexCliTest (11)
- CodexModelCatalogTest (2)
- CodexOutputTest (1)
- CodexProgressTest (7)
- CodexTestingOutageTest (2)
- PromptUpgradeTest (7)
- GitCliTest (2)
- RetiredWorkspaceTest (1)
- GitHubAppTest (7)
- MatrixConnectionsTest (4)
- ExecutablePathTest (3)

### Coordination

Preserve thread ordering, single ownership or visibility across readers. The remaining waits observe queue membership, running state, admission, callbacks or locks. Immediate fake success would hide early release or stale results.

- ManagedLeaseTest (8)
- ResourceLeaseManagerTest (8)
- DreamScheduleTest (2)
- BoardJobsTest (2)
- McpUsageTest (5)
- MatrixDispatchTest (3)
- DeliveryHandoverTest (3)
- InstructionReviewRestartTest (1)
- TicketProgressTest (5)
- BoardUsageTest (6)
- CategoryIdentityTest (5)
- PublicationCacheTest (3)
- TicketQueriesTest (4)
- TicketCacheTest (9)
- TicketConcurrencyTest (6)
- AgentBoardRouteTest (5)
- BoardProblemLookupTest (5)
- GitTransferTest (4)
- MatrixDeviceStorageTest (8)
- MatrixSessionsTest (6)

### Request and application wiring

Keep the app or route fixture for listener conditions, binding, access, session state, model or rendered output. Direct rule calls cannot observe the same interactions.

- StandbyTest (1)
- BoardConnectionTest (5)
- BoardSetupControllerTest (4)
- MemoryControllerTest (1)
- PromptSettingsControllerTest (6)
- SkillControllerTest (4)
- RemoteYoloTest (5)

### Existing doubles

Already exercise decisions with local collaborators or doubles. Preserve request contents, errors and forbidden calls at those seams.

- HarnessActivityTest (4)
- TicketCostEstimatorTest (2)
- BoardDeploymentScheduleTest (4)
- DeploymentScheduleTest (3)
- MachineProbeTest (3)
- MetricsServiceTest (1)
- HomepageTest (2)
- BoardMcpInstallationTest (6)
- BoardMcpStatusTest (4)
- BoardSkillsTest (4)
- TicketMergePlanTest (2)
- KnowledgePublicationTest (1)
- TicketActionManagerTest (2)
- InvestigationMetricsTest (2)
- LensControllerTest (1)
- OperationStreamTest (2)
- InvestigationStatisticsTest (2)
- BoardToolsTest (1)
- CodebaseToolsTest (1)
- ManagedTestingCallsTest (8)
- PreparationTimerTest (1)
- HarnessQuotaCacheTest (1)
- GitPublicationTest (5)
- GitHubWebsiteTest (7)
- BotVerificationTest (4)
- MatrixProviderTest (3)
- YouTubeDataApiTest (3)

### Focused contracts

Keep direct examples, format and adapter contracts, and the two bytecode dependency rules. Inputs, protocol variants and negative assertions distinguish regressions even when the same method is parameterized.

- DreamInvestigationTest (2)
- AnswerPreviewTest (5)
- BlogAnnouncementsTest (1)
- DestinationTest (2)
- BlogLocationTest (1)
- ScreenshotGridTest (1)
- OpusPacketTest (2)
- WebmRecordingTest (3)
- CoalescingTaskTest (2)
- CanaiLogsTest (1)
- TabImageTest (2)
- EditBriefTest (4)
- PromptMemoriesTest (1)
- PromptPlaceholderHelpTest (2)
- TicketIdTest (2)
- TicketStatusTest (3)
- InputQuestionTest (3)
- InterviewResultsTest (2)
- TemplateTextTest (1)
- QuotaDisplayTest (3)
- TokenBreakdownTest (1)
- KnowledgeFilterTest (2)
- MarkdownRendererTest (3)
- PreparationBenchmarksTest (1)
- WorkflowSummaryTest (1)
- TicketStatisticsTest (7)
- CodexContextTest (2)
- CodexMcpConfigTest (4)
- CodexToolsTest (1)
- CodexTelemetryTest (2)
- CodexTimingTest (3)
- TestCommandTest (2)
- TimingIntervalsTest (5)
- AttemptExportsTest (4)
- PromptContractsTest (32)
- PromptTemplateTest (2)
- GitCloneUrlTest (2)
- GitMcpInstallationTest (1)
- GitHubPagesAvailabilityTest (2)
- DiscordProviderTest (13)
- MatrixEncryptionTest (2)
- TrixnityLoginTest (9)
- SlackProviderTest (11)
- IdGeneratorTest (2)
- ArchitectureTest (2)

### Native deployments, hooks and process handover

The process boundary, exit code, real build, deployment pin or surviving connection is the observation. Keep the explicit manual selection.

- BoardDeploymentIT (1)
- HomepageBuildIT (1)
- PowerShellDeploymentIT (1 focused drain, 1 opt-in extreme lifecycle)
- TicketStageHooksIT (3)
- HookCommandIT (1)
- AgentMcpHandoverIT (1)
- BoardCallbackProcessIT (1)

### Filesystem, scale and encrypted delivery

Retain native links, locks, Git bytes, interrupted writes, real cache costs and the opt-in encrypted publication. An in-memory store or scripted acknowledgement cannot establish those properties.

- TicketFilesystemIT (5)
- InputFilesystemIT (1)
- TicketCacheScaleIT (1)
- MatrixIT (1)

### Git history

Keep actual object identities, ancestry, ref races, worktrees, index content, recovery and cleanup under Git.

- GitBoardHistoryIT (3)
- GitMcpInstallationIT (6)
- GitMergeIT (23)
- GitPagesBranchIT (3)
- GitRemoteIT (4)
- GitSkillsIT (5)
- GitTicketWorkspaceIT (8)
- GitWorkspaceCleanupIT (6)

### Browser logic

These Node cases already use local data, synthetic DOM and transport events or controlled promises. Keep the state transitions and failure variants. The investigation event timer is a captured callback. Test approval includes all five generated action outcomes.

- advice-chat.test.mjs (4)
- attachment-paste.test.mjs (3)
- board-filter.test.mjs (6)
- board-progress.test.mjs (8)
- board-selection.test.mjs (3)
- board-whip.test.mjs (2)
- connection-recovery.test.mjs (2)
- dashboard-recommendations.test.mjs (2)
- investigation-context.test.mjs (3)
- investigation-draft.test.mjs (3)
- investigation-events.test.mjs (9)
- investigation-review.test.mjs (10)
- investigation-visibility.test.mjs (1)
- knowledge-text.test.mjs (3)
- metrics.test.mjs (2)
- notification-audio.test.mjs (2)
- notification-events.test.mjs (4)
- notification-settings.test.mjs (2)
- notification-sounds.test.mjs (11)
- operation-stream.test.mjs (2)
- publishing.test.mjs (1)
- test-approval.test.mjs (14)
- ticket-dependencies.test.mjs (1)
- ticket-diagnostic.test.mjs (1)
- ticket-history.test.mjs (4)
- ticket-progress.test.mjs (1)
- ticket-statistics.test.mjs (1)

### Devlog preview

Keep the direct parser and renderer calls for URL bases, timestamps, escaped text, empty logs, malformed entries and changed markup. No Git tree is needed here.

- latest.test.mjs (7)
