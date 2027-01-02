#!/usr/bin/env bash
# retry-lost-runners.sh <run id>: re-runs the failed jobs of a build run when GitHub lost some of them before they began
# (queued, no runner ever took them, cancelled by GitHub 15 minutes later with no step run, the annotation "The job was
# not acquired by Runner of type hosted even after multiple attempts": macOS arm64 capacity), as a person would with
# "Re-run failed jobs", until the run passes or it has had RETRY_MAX_ATTEMPTS attempts. A run with any other failure is
# left as it is: that is for a person to read, not to retry away.
# Needs GH_TOKEN (actions: write, checks: read) and GITHUB_REPOSITORY; gh and jq on the PATH.
set -euo pipefail

run="${1:?usage: retry-lost-runners.sh <run id>}"
repo="${GITHUB_REPOSITORY:?}"
max="${RETRY_MAX_ATTEMPTS:-4}"
poll="${RETRY_POLL_SECONDS:-30}"
deadline_s="${RETRY_WAIT_SECONDS:-3600}"
lost_mark='The job was not acquired by Runner'

run_json() { gh api "repos/$repo/actions/runs/$run"; }

# Waits, up to deadline_s, until jq's test $1 holds on the run; fails past it.
wait_until() {
  local until=$((SECONDS + deadline_s))
  until run_json | jq -e "$1" >/dev/null; do
    if [ "$SECONDS" -ge "$until" ]; then
      echo "::error::run $run: not $2 after ${deadline_s}s"
      return 1
    fi
    sleep "$poll"
  done
}

# The ids of the attempt's jobs that didn't pass and weren't skipped, one "id conclusion" a line.
unfinished() {
  gh api "repos/$repo/actions/runs/$run/attempts/$1/jobs?per_page=100" \
    | jq -r '.jobs[] | select(.conclusion != "success" and .conclusion != "skipped" and .conclusion != "neutral")
             | "\(.id) \(.conclusion)"'
}

is_lost() {
  gh api "repos/$repo/check-runs/$1/annotations" \
    | jq -e --arg m "$lost_mark" 'any(.[]; .message | startswith($m))' >/dev/null
}

while :; do
  wait_until '.status == "completed"' "completed"
  json=$(run_json)
  attempt=$(jq -r .run_attempt <<<"$json")
  if [ "$(jq -r .conclusion <<<"$json")" = success ]; then
    echo "run $run passed on attempt $attempt"
    exit 0
  fi
  failed=$(unfinished "$attempt")
  lost=0
  other=0
  while read -r id conclusion; do
    [ -n "$id" ] || continue
    if [ "$conclusion" = cancelled ] && is_lost "$id"; then
      lost=$((lost + 1))
      echo "job $id: lost before it began (no runner took it)"
    else
      other=$((other + 1))
      echo "job $id: $conclusion, not a lost runner"
    fi
  done <<<"$failed"
  if [ "$lost" -eq 0 ] || [ "$other" -gt 0 ]; then
    echo "run $run attempt $attempt: $lost lost, $other failed otherwise: left for a person"
    exit 0
  fi
  if [ "$attempt" -ge "$max" ]; then
    echo "::error::run $run: jobs lost before they began on attempt $attempt of $max: GitHub had no runner for them"
    exit 1
  fi
  echo "run $run attempt $attempt: $lost job(s) lost before they began: re-running the failed jobs"
  gh api -X POST "repos/$repo/actions/runs/$run/rerun-failed-jobs" >/dev/null
  wait_until ".run_attempt > $attempt" "re-run"
done
