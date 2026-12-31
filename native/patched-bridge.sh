#!/bin/bash
# The steps natives.yml runs on a bridge's checkout (the current directory), in its jobs that test and build it:
#   patched-bridge.sh apply <patches dir> [patch…]   applies each patch (git apply --check first); one that doesn't fails
#   patched-bridge.sh vars <asset prefix>            prints PKG= and TAGS= for $GITHUB_ENV: the main package and tags
#   patched-bridge.sh test <patches dir> [patch…]    runs the Test functions the patches add or change (a +func line, or
#                                                     a hunk inside one), only those, in their packages, with $TAGS, on
#                                                     this machine (not cross-compiled); fails if any of them didn't run
#   patched-bridge.sh module <patches dir> <version> [patch…]
#                                                     patches the bridge's mautrix-go (maunium.net/go/mautrix), which must
#                                                     be <version> as go.mod resolves it: a copy of that module in
#                                                     ../mautrix-go, each patch applied there, go.mod replaced with it
#   patched-bridge.sh module-test <patches dir> [patch…]   as test, for the Test functions in those mautrix-go patches
# Patch names were checked by natives.yml's plan ([\w.-]+\.patch); the prefix too ([\w.-]+).
set -eo pipefail
cmd="$1"; shift

# patch_in <where> <label> <patches dir> <patch…>: applies each patch in <where>, checked first (git apply --check);
# one that is missing or doesn't apply fails, named <label><patch>.
patch_in() {
  local where="$1" label="$2" dir="$3" name p; shift 3
  for name in "$@"; do
    p="$dir/$name"
    [ -f "$p" ] || { echo "::error::$label$name is missing from the checkout"; exit 1; }
    p="$(cd "$(dirname "$p")" && pwd)/$name"
    (cd "$where" && git apply --check "$p") || { echo "::error::$label$name doesn't apply to $where"; exit 1; }
    (cd "$where" && git apply "$p")
    echo "Applied $label$name"
  done
}
case "$cmd" in
  apply)
    dir="$1"; shift
    [ $# -gt 0 ] || { echo "No patches"; exit 0; }
    patch_in . "" "$dir" "$@"
    git diff --stat
    ;;
  vars)
    # bridgev2 bridges have their main in cmd/<name>; the legacy Discord bridge at the root. Legacy: its mautrix-go has
    # no goolm, only cgo libolm, so no crypto at all (Unichat turns bridge encryption off anyway). In the release notes.
    if [ -d "./cmd/$1" ]; then printf 'PKG=./cmd/%s\nTAGS=goolm\n' "$1"; else printf 'PKG=.\nTAGS=goolm,nocrypto\n'; fi
    ;;
  module)
    dir="$1"; want="$2"; shift 2
    [ $# -gt 0 ] || { echo "No mautrix-go patches"; exit 0; }
    mod=maunium.net/go/mautrix
    have="$(go list -mod=mod -m -f '{{.Version}}{{with .Replace}} replaced{{end}}' "$mod")"
    [ "$have" = "$want" ] || { echo "::error::$mod is $have here, not $want (native/patches/mautrix-go/$want)"; exit 1; }
    go mod download "$mod"
    from="$(go list -mod=mod -m -f '{{.Dir}}' "$mod")"
    to="$(cd .. && pwd)/mautrix-go"
    rm -rf "$to" && cp -R "$from" "$to" && chmod -R u+w "$to"
    patch_in "$to" "mautrix-go/$want/" "$dir" "$@"
    go mod edit -replace "$mod=../mautrix-go"
    ;;
  test|module-test)
    # A bridge's patches name its own packages (./<dir>); mautrix-go's are tested from the bridge, as it builds them.
    # go test's vet type-checks mautrix-go v0.34.0 at its go.mod's go 1.26 and rejects its encoding/json/v2 (1.27),
    # which go build accepts: vet is off there.
    root=.; vet=; [ "$cmd" = module-test ] && root=maunium.net/go/mautrix vet=-vet=off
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
    for d in $dirs; do go test -mod=mod $vet -tags "$TAGS" -v -run "$run" "$root/$d" | tee -a "$out"; done
    # go test passes when -run matches nothing (a renamed function, one behind a build tag): each one must have run.
    for n in $names; do
      grep -q "^=== RUN   $n\$" "$out" || { echo "::error::$n never ran"; exit 1; }
    done
    ;;
  *)
    echo "usage: patched-bridge.sh apply|vars|test|module|module-test …" >&2; exit 2
    ;;
esac
