#!/usr/bin/env bash
# Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
# Overlay build, used by the AI agents that develop Quakesphere: the sealed build box only sees a small folder of
# changed files, so this script downloads the published repo at a pinned commit, lays the changed files over
# it, records exactly what was overlaid, and then runs the normal headless build (ci/build-headless.sh).
#   BASE_REPO  owner/name on GitHub          (default munimtechnologies/quakesphere)
#   BASE_SHA   commit the changes apply to    (default below; the commit the overlay was written against)
#   OVERLAY    folder holding the changed files at their repo paths (default /work)
set -u
BASE_REPO=${BASE_REPO:-munimtechnologies/quakesphere}
BASE_SHA=${BASE_SHA:-f6fd4287cdd9be90dc7719b2cbbba7ae94f2d3be}
OVERLAY=${OVERLAY:-/work}
OUT=${OUT:-/out}
mkdir -p "$OUT"
REPORT="$OUT/overlay.txt"
: > "$REPORT"

# The base tree, from three sources in turn (codeload, the GitHub API tarball, git), so one outage does not
# waste a queued build.
fetch_base() {
  rm -rf /tmp/base && mkdir -p /tmp/base
  curl -fsSL --retry 3 -o /tmp/base.tgz "https://codeload.github.com/$BASE_REPO/tar.gz/$BASE_SHA" \
    && tar -xzf /tmp/base.tgz -C /tmp/base --strip-components=1 && return 0
  echo "codeload failed; trying api.github.com" | tee -a "$REPORT"
  rm -rf /tmp/base && mkdir -p /tmp/base
  curl -fsSL --retry 3 -o /tmp/base.tgz "https://api.github.com/repos/$BASE_REPO/tarball/$BASE_SHA" \
    && tar -xzf /tmp/base.tgz -C /tmp/base --strip-components=1 && return 0
  echo "api tarball failed; trying git" | tee -a "$REPORT"
  rm -rf /tmp/base
  command -v git > /dev/null || (apt-get update -qq && DEBIAN_FRONTEND=noninteractive apt-get install -y -qq git > /dev/null)
  git init -q /tmp/base && git -C /tmp/base fetch -q --depth 1 "https://github.com/$BASE_REPO.git" "$BASE_SHA" \
    && git -C /tmp/base checkout -q FETCH_HEAD && rm -rf /tmp/base/.git && return 0
  return 1
}
fetch_base
RC=$?
echo "BASE $BASE_REPO@$BASE_SHA rc=$RC files=$(find /tmp/base -type f 2>/dev/null | wc -l)" | tee -a "$REPORT"
if [ "$RC" != "0" ] || [ ! -f /tmp/base/ci/build-headless.sh ]; then
  echo "RESULT base tree unavailable; nothing built" | tee -a "$REPORT" "$OUT/steps.txt"
  exit 0
fi

# Every overlaid file, marked new or changed against the base.
( cd "$OVERLAY" && find . -type f | sed 's#^\./##' | sort ) | while read -r F; do
  if [ -f "/tmp/base/$F" ]; then
    if cmp -s "$OVERLAY/$F" "/tmp/base/$F"; then echo "same    $F"; else echo "changed $F"; fi
  else
    echo "new     $F"
  fi
done | tee -a "$REPORT"
cp -r "$OVERLAY/." /tmp/base/
echo "OVERLAY rc=$?" | tee -a "$REPORT"

# Hand over to the normal build; it writes steps.txt, test results, the APK and the API dump to $OUT.
sed 's/\r$//' /tmp/base/ci/build-headless.sh > /tmp/build-headless.sh
SRC=/tmp/base OUT="$OUT" bash /tmp/build-headless.sh
exit 0
