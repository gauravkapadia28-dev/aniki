#!/usr/bin/env bash
# Puts a folder of test results on a branch of its own, where it can be read without GitHub's web pages. Each branch that
# is worked on has its own results, or work side by side would write over each other's.
set -euo pipefail
to="ci-out-${GITHUB_REF_NAME//\//-}-$2"
format=$(git rev-parse --show-object-format)
mkdir -p "$1" && cd "$1"
rm -rf .git && git init -q -b out --object-format="$format"
date -u +"%FT%TZ run $GITHUB_RUN_NUMBER commit $GITHUB_SHA" > run.txt
git add -A
git -c user.name=build -c user.email=build@users.noreply.github.com commit -qm "Results of run $GITHUB_RUN_NUMBER"
for pause in 1 5 15; do
  git push -qf "https://x-access-token:$TOKEN@github.com/$GITHUB_REPOSITORY" "out:$to" && exit 0
  sleep $pause
done
exit 1
