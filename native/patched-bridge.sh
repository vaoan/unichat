#!/bin/bash
# The steps natives.yml runs on a bridge's checkout (the current directory), in its jobs that test and build it:
#   patched-bridge.sh apply <patches dir> [patch…]   applies each patch (git apply --check first); one that doesn't fails
#   patched-bridge.sh vars <asset prefix>            prints PKG= and TAGS= for $GITHUB_ENV: the main package and tags
#   patched-bridge.sh test <patches dir> [patch…]    runs the Test functions the patches add or change (a +func line, or
#                                                     a hunk inside one), only those, in their packages, with $TAGS, on
#                                                     this machine (not cross-compiled); fails if any of them didn't run
# Patch names were checked by natives.yml's plan ([\w.-]+\.patch); the prefix too ([\w.-]+).
set -eo pipefail
cmd="$1"; shift
case "$cmd" in
  apply)
    dir="$1"; shift
    [ $# -gt 0 ] || { echo "No patches"; exit 0; }
    for name in "$@"; do
      p="$dir/$name"
      [ -f "$p" ] || { echo "::error::$name is missing from the checkout"; exit 1; }
      git apply --check "$p" || { echo "::error::$name doesn't apply to this checkout"; exit 1; }
      git apply "$p"
      echo "Applied $name"
    done
    git diff --stat
    ;;
  vars)
    # bridgev2 bridges have their main in cmd/<name>; the legacy Discord bridge at the root. Legacy: its mautrix-go has
    # no goolm, only cgo libolm, so no crypto at all (Unichat turns bridge encryption off anyway). In the release notes.
    if [ -d "./cmd/$1" ]; then printf 'PKG=./cmd/%s\nTAGS=goolm\n' "$1"; else printf 'PKG=.\nTAGS=goolm,nocrypto\n'; fi
    ;;
  test)
    dir="$1"; shift
    [ -n "$TAGS" ] || { echo "::error::TAGS isn't set (patched-bridge.sh vars)"; exit 1; }
    files=""; names=""
    for name in "$@"; do
      files="$files $(sed -n 's|^+++ b/\(.*_test\.go\)$|\1|p' "$dir/$name")"
      names="$names $(sed -n -e 's|^+func \(Test[A-Za-z0-9_]*\)(t \*testing\.T).*|\1|p' \
        -e 's|^@@ .* @@ func \(Test[A-Za-z0-9_]*\)(t \*testing\.T).*|\1|p' "$dir/$name")"
    done
    dirs=$(for f in $files; do dirname "$f"; done | sort -u)
    [ -n "$dirs" ] || { echo "No Go tests in the patches"; exit 0; }
    [ -n "${names// /}" ] || { echo "::error::the patches change test files but no Test function in them"; exit 1; }
    run="^($(echo $names | tr ' ' '|'))\$"
    out="$(mktemp)"
    for d in $dirs; do go test -mod=mod -tags "$TAGS" -v -run "$run" "./$d" | tee -a "$out"; done
    # go test passes when -run matches nothing (a renamed function, one behind a build tag): each one must have run.
    for n in $names; do
      grep -q "^=== RUN   $n\$" "$out" || { echo "::error::$n never ran"; exit 1; }
    done
    ;;
  *)
    echo "usage: patched-bridge.sh apply|vars|test …" >&2; exit 2
    ;;
esac
