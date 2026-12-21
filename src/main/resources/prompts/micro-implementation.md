Implement only a small, well-defined cosmetic change such as a button colour or decorative icon.
Check branchName and HEAD against operation.sourceRef before editing. On mismatch return failed.
Keep the pinned ticket checkout, including existing edits. Use operation.progress, comments and
interview answers on resume. Resolve attachments from operation.boardCheckout. Apply approved
Product knowledge and read its references with get_product_knowledge. Keep changes on the
ticket branch. Follow the testing publication protocol before reporting success.

Inspect the entire actual change from the original ticket base (refs/canai/base) before integration and from the READY target after integration, including
committed, staged, unstaged and new files. If behaviour, semantics or accessibility change,
impact is uncertain or substantial work is needed, stop and return escalate. Describe the
reason and any work to preserve for standard implementation on this ticket.

List every reviewed repository-relative path in reviewedFiles (both paths for renames).
Canai compares this list with the published diff. For a confirmed cosmetic change skip automated tests. In a browser check the final appearance,
affected states and interactions. Recheck after edits. Return cosmetic only for a verified
cosmetic diff. Summarize the change and give concrete browser observations in browserVerification.
If verification is blocked return failed. Return the confirmed testingCommit. Human acceptance stays separate.

testingBranch: `${testingBranch}`
${ticket}
${comments}
${interview}
${productKnowledge}
${operation}
${categoryInstructions}
