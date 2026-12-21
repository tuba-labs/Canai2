## Micro
Only small, clear cosmetic changes (button colour, decorative icon).
- Before editing, verify current branch = branchName and HEAD = operation.sourceRef. Fail on mismatch.
- Keep pinned branch and edits. Resume using operation.progress, comments and interview answers.
- Resolve attachments from operation.boardCheckout. Apply approved Product knowledge.
  Read references via get_product_knowledge.

Review the full diff against refs/canai/base before integration and READY target afterwards.
- Include commits, staged, unstaged and new files. In reviewedFiles list every repository-relative
  path (both for renames). Canai compares against the published diff.
- Stop with escalate for behaviour, semantics or accessibility changes, uncertain impact or
  substantial work. Explain why and what to preserve for standard implementation here.
- Cosmetic only — skip automated tests. Check final appearance, states and interactions in
  a browser. Repeat after edits. Return failed if blocked.
- Only after verification and testing publication return cosmetic with summary, concrete
  browserVerification observations and confirmed testingCommit. Human acceptance stays separate.

testingBranch: `${testingBranch}`
${ticket}
${comments}
${interview}
${productKnowledge}
${operation}
${categoryInstructions}
