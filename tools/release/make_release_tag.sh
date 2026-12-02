#!/bin/sh
# make_release_tag.sh <tag> <titel> <body.md> <datei>...
# Baut einen elternlosen Commit mit payload/ + publish-release.yml und pusht nur den Tag.
# Der Workflow .github/workflows/publish-release.yml legt daraus das GitHub-Release an.
set -e
tag="$1"; title="$2"; body="$3"; shift 3
repo_root=$(git rev-parse --show-toplevel)
wt=$(mktemp -d)
git -C "$repo_root" worktree add --detach "$wt" HEAD >/dev/null
cd "$wt"
git checkout -q --orphan "tmp-$tag"
git rm -rq --cached . ; find . -mindepth 1 -maxdepth 1 ! -name .git -exec rm -rf {} +
mkdir -p .github/workflows payload/files
cp "$repo_root/.github/workflows/publish-release.yml" .github/workflows/
printf '%s\n' "$title" > payload/TITLE
cp "$body" payload/BODY.md
: > payload/SHA256SUMS
for f in "$@"; do
  b=$(basename "$f")
  (cd "$(dirname "$f")" && sha256sum "$b") >> payload/SHA256SUMS
  if [ "$(stat -c %s "$f")" -gt 99614720 ]; then split -b 95M "$f" "payload/files/$b.part-"; else cp "$f" payload/files/; fi
done
git add -A
git -c user.name=Claude -c user.email=noreply@anthropic.com commit -qm "Release-Nutzlast $tag"
git tag "$tag"
git push origin "refs/tags/$tag"
cd "$repo_root"; git worktree remove --force "$wt"; git branch -D "tmp-$tag" >/dev/null 2>&1 || true
