#!/bin/bash
# A legutóbbi CI futás állapota és a bukott tesztek; a képeket, jelentéseket és az APK-t a /tmp/p mappába teszi.
REPO=botondjani/edz-s
R=$(gh api "repos/$REPO/actions/runs?per_page=1" --jq '.workflow_runs[0]|[.id,.run_number,.head_sha[:7],.status,.conclusion]|@tsv'); echo "$R"; R=${R%%$'\t'*}
J=$(gh api "repos/$REPO/actions/runs/$R/jobs" --jq '.jobs[0].id')
gh api "repos/$REPO/actions/jobs/$J/logs" 2>/dev/null | cut -c30-330 | grep -E '^e: |FAILED|tests completed' | head -20
git fetch -q origin proba && echo "proba: $(git log -1 --format=%s FETCH_HEAD)"
rm -rf /tmp/p && mkdir /tmp/p && git archive FETCH_HEAD | tar x -C /tmp/p
grep -hE '<testsuite |<failure|<error' -A3 /tmp/p/*.xml | grep -v 'properties\|testcase\|system-out\|^--' | cut -c1-260 | head -40
