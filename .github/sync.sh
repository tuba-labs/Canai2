#!/usr/bin/env bash
set -euo pipefail

git config user.name 'github-actions[bot]'
git config user.email '41898282+github-actions[bot]@users.noreply.github.com'

# The owner may have edited the homepage since the last blog publication.
if [[ "$(git rev-parse --is-shallow-repository)" == true ]]; then
  git fetch --no-tags --no-recurse-submodules --unshallow origin refs/heads/gh-pages
fi

# Always reconcile both current heads, even if a new article arrived during this run.
for attempt in 1 2 3; do
  git fetch --no-tags --no-recurse-submodules origin \
    refs/heads/gh-pages:refs/remotes/origin/gh-pages \
    refs/heads/canai-blog:refs/remotes/origin/canai-blog
  site=$(git rev-parse refs/remotes/origin/gh-pages)
  blog=$(git rev-parse refs/remotes/origin/canai-blog)
  tree=$(node .github/prepare.mjs "$site" "$blog")
  commit=$site
  if [[ "$tree" != "$(git rev-parse "$site^{tree}")" ]]; then
    commit=$(git commit-tree "$tree" -p "$site" -m "Publish project website from canai-blog $blog")
  fi

  heads=$(git ls-remote --heads origin refs/heads/gh-pages refs/heads/canai-blog)
  if [[ "$(awk '$2 == "refs/heads/gh-pages" {print $1}' <<< "$heads")" != "$site" ||
        "$(awk '$2 == "refs/heads/canai-blog" {print $1}' <<< "$heads")" != "$blog" ]]; then
    echo "Inputs moved on attempt $attempt. Rebuilding from current heads."
    continue
  fi

  # A concurrent website edit after the check rejects this ordinary fast-forward push.
  if [[ "$commit" != "$site" ]] && ! git push origin "$commit:refs/heads/gh-pages"; then
    echo "Push unconfirmed on attempt $attempt. Rechecking both branches."
    continue
  fi
  echo "Website $commit from blog $blog"
  echo "commit=$commit" >> "$GITHUB_OUTPUT"
  exit 0
done
echo "Unable to confirm publication. Check branch history and write permissions." >&2
exit 1
