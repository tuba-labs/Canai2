package org.tubalabs.canai.http.ticket;

import java.util.Objects;
import java.util.Optional;
import org.springframework.validation.BindingResult;
import org.tubalabs.canai.board.ticket.ReleaseCandidate;

record ReleaseCandidateForm(String commitId, String targetBranch, String tagName) {
  ReleaseCandidateForm {
    commitId = Objects.toString(commitId, "").strip();
    targetBranch = Objects.toString(targetBranch, "").strip();
    tagName = Objects.toString(tagName, "").strip();
  }

  static ReleaseCandidateForm from(ReleaseCandidate release) {
    return new ReleaseCandidateForm(release.commitId(), release.targetBranch(), release.tagName());
  }

  Optional<ReleaseCandidate> validate(String sourceBranch, BindingResult binding) {
    if (!ReleaseCandidate.validCommitId(commitId)) {
      binding.rejectValue("commitId", "invalid", "Enter a full 40- or 64-character commit ID.");
    }
    if (!ReleaseCandidate.validTarget(targetBranch, sourceBranch)) {
      binding.rejectValue("targetBranch", "invalid",
          "Enter a Git branch name different from the testing branch.");
    }
    if (!ReleaseCandidate.validTag(tagName)) {
      binding.rejectValue("tagName", "invalid", "Enter a valid Git tag name.");
    }
    return binding.hasErrors() ? Optional.empty()
        : Optional.of(new ReleaseCandidate(commitId, sourceBranch, targetBranch, tagName));
  }
}
