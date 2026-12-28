#!/bin/bash
# natives.yml's publish and smoke-windows: moves what the run's jobs uploaded into one folder, only as expected.
#   collect-natives.sh <downloaded dir> <out dir> <artifact>=<file> …
# Each artifact (a folder of <downloaded dir>, as download-artifact writes them without merge-multiple) must be one of
# those named, hold exactly that one file and nothing else, and every one named must be there. A job's third-party code
# (a bridge's Go build, tuwunel's crates' build scripts) could upload an extra artifact holding another's file name:
# merged, one copy silently replaced the other, and the release carried it. Anything else fails the run.
# Plain bash 3 (macOS's, where its test runs): no associative arrays.
set -eo pipefail
from="$1" out="$2"; shift 2
mkdir -p "$out"
for d in "$from"/*; do
  [ -e "$d" ] || continue
  name="$(basename "$d")" file=""
  for pair in "$@"; do [ "${pair%%=*}" = "$name" ] && file="${pair#*=}"; done
  [ -n "$file" ] || { echo "::error::unexpected artifact $name"; exit 1; }
  [ -d "$d" ] && [ "$(ls -A "$d")" = "$file" ] && [ -f "$d/$file" ] && [ ! -L "$d/$file" ] \
    || { echo "::error::artifact $name must hold only $file: $(ls -A "$d" 2>/dev/null | tr '\n' ' ')"; exit 1; }
  [ ! -e "$out/$file" ] || { echo "::error::$file came twice"; exit 1; }
  mv "$d/$file" "$out/$file"
done
for pair in "$@"; do
  [ -f "$out/${pair#*=}" ] || { echo "::error::missing artifact ${pair%%=*}"; exit 1; }
done
echo "Collected $(ls "$out" | wc -l | tr -d ' ') files"
