#!/usr/bin/env bash
# retry-lost-runners.sh <run id> [<attempt it waits to be past>] [<waits so far>]: one look at a build run, once it has
# finished. When GitHub lost some of its jobs before they began (queued, no runner ever took them, cancelled by GitHub 15
# minutes later with no step run, the annotation "The job was not acquired by Runner of type hosted even after multiple
# attempts": macOS arm64 capacity) and those are all that failed, it re-runs the failed jobs, as a person would with
# "Re-run failed jobs", and hands the re-run to a new dispatch of its workflow, which looks at it once it has finished:
# a job of its own each time, so no job waits longer than one attempt. It stops at RETRY_MAX_ATTEMPTS attempts. A run
# with any other failure is left as it is: that is for a person to read, not to retry away.
# Needs GH_TOKEN (actions: write, checks: read), GITHUB_REPOSITORY and GITHUB_REF_NAME (the ref to dispatch); gh and jq.
set -euo pipefail

run="${1:?usage: retry-lost-runners.sh <run id> [<attempt it waits to be past>] [<waits so far>]}"
after="${2:-0}"
waits="${3:-0}"
for n in "$run" "$after" "$waits"; do
  [[ $n =~ ^[0-9]+$ ]] || { echo "::error::not a number: $n"; exit 2; }
done
repo="${GITHUB_REPOSITORY:?}"
max="${RETRY_MAX_ATTEMPTS:-4}"
max_waits="${RETRY_MAX_WAITS:-2}"
poll="${RETRY_POLL_SECONDS:-30}"
# Under the job's timeout-minutes (retry-lost-runners.yml): past it, the wait is handed on, not killed.
deadline_s="${RETRY_WAIT_SECONDS:-10200}"
build=.github/workflows/build.yml
lost_mark='The job was not acquired by Runner of type hosted'

run_json() { gh api "repos/$repo/actions/runs/$run"; }

# A new dispatch of this workflow, to look at the run once attempt $1 is past.
hand_on() {
  gh workflow run retry-lost-runners.yml -R "$repo" --ref "${GITHUB_REF_NAME:?}" -f run_id="$run" -f after="$1" -f waits="$2"
}

# The attempt's jobs that didn't pass and weren't skipped, one "id conclusion never-ran" a line.
unfinished() {
  gh api "repos/$repo/actions/runs/$run/attempts/$1/jobs?per_page=100" \
    | jq -r '.jobs[] | select(.conclusion != "success" and .conclusion != "skipped" and .conclusion != "neutral")
             | "\(.id) \(.conclusion) \((.steps | length) == 0 and (.runner_id // 0) == 0)"'
}

# No runner took it: cancelled before a step, with GitHub's own annotation (a job that ran could write one itself).
is_lost() {
  [ "$2" = cancelled ] && [ "$3" = true ] || return 1
  gh api "repos/$repo/check-runs/$1/annotations" \
    | jq -e --arg m "$lost_mark" 'any(.[]; .message | startswith($m))' >/dev/null
}

# A dispatch by hand can name any run: only the build's are waited for.
if [ "$(run_json | jq -r .path)" != "$build" ]; then
  echo "run $run is not $build: left as it is"
  exit 0
fi

until=$((SECONDS + deadline_s))
until run_json | jq -e --argjson after "$after" '.status == "completed" and .run_attempt > $after' >/dev/null; do
  if [ "$SECONDS" -ge "$until" ]; then
    if [ "$waits" -lt "$max_waits" ]; then
      echo "run $run: still going after ${deadline_s}s: handed to a new look"
      hand_on "$after" $((waits + 1))
      exit 0
    fi
    echo "::error::run $run: not finished past attempt $after after $((waits + 1)) waits of ${deadline_s}s"
    exit 1
  fi
  sleep "$poll"
done

json=$(run_json)
attempt=$(jq -r .run_attempt <<<"$json")
if [ "$(jq -r .conclusion <<<"$json")" = success ]; then
  echo "run $run passed on attempt $attempt"
  exit 0
fi
failed=$(unfinished "$attempt")
lost=0
other=0
while read -r id conclusion never_ran; do
  [ -n "$id" ] || continue
  if is_lost "$id" "$conclusion" "$never_ran"; then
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
hand_on "$attempt" 0
