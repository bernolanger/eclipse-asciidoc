#!/usr/bin/env bash
#
# update-tck.sh - re-vendor the Eclipse AsciiDoc TCK (subset) from GitLab.
#
# Usage:
#   scripts/tck/update-tck.sh [--dry-run] [target-dir]
#
#   target-dir  default: tests/com.vogella.asciidoc.lsp.server.tests/tck
#   --dry-run   report only, write nothing
#
# Token:
#   The upstream repo is public, no auth needed. Optionally set $TCK_TOKEN
#   to send it as PRIVATE-TOKEN header (e.g. for rate limits).
#
# Scope (fixed, see SCOPE FILTER below):
#   Only tests/block/** and tests/inline/** are vendored.
#   tests/preprocessor/** is deliberately EXCLUDED - conditional directives,
#   include and ifeval are out of scope for this project's parser
#   (see docs/syntax-coverage.md); vendoring them would suggest support
#   we do not implement.
#
# Behavior:
#   - fetches the recursive tree + main commit SHA via the GitLab API
#   - downloads in-scope files via /-/raw/<sha>/<path>, pinned to that SHA
#   - writes only files that are new or content-changed (atomic tmp+mv)
#   - deletes vendored files under <target>/block and <target>/inline that
#     no longer exist upstream (never touches anything outside those dirs,
#     e.g. README.adoc)
#   - updates the provenance (SHA + date) in the target README only when
#     files actually changed
#   - exit 0 also on changes; non-zero only on API/network errors
set -euo pipefail

PROJ="eclipse%2Fasciidoc-lang%2Fasciidoc-tck"
API="https://gitlab.eclipse.org/api/v4/projects/$PROJ"
WEB="https://gitlab.eclipse.org/eclipse/asciidoc-lang/asciidoc-tck"
BRANCH="main"

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
DRY_RUN=0
TARGET=""

for arg in "$@"; do
  case "$arg" in
    --dry-run) DRY_RUN=1 ;;
    -h|--help)
      sed -n '3,31p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'
      exit 0 ;;
    -*)
      echo "error: unknown option: $arg" >&2; exit 1 ;;
    *)
      [ -z "$TARGET" ] || { echo "error: multiple target dirs given" >&2; exit 1; }
      TARGET="$arg" ;;
  esac
done
[ -n "$TARGET" ] || TARGET="$REPO_ROOT/tests/com.vogella.asciidoc.lsp.server.tests/tck"

for tool in curl jq; do
  command -v "$tool" >/dev/null 2>&1 || { echo "error: $tool is required but not found" >&2; exit 1; }
done

AUTH=()
[ -n "${TCK_TOKEN:-}" ] && AUTH=(-H "PRIVATE-TOKEN: $TCK_TOKEN")

# fetch <url> <outfile> - with retry/backoff; Eclipse GitLab rate-limits
# (HTTP 429) aggressive or shared-IP clients.
fetch() {
  local url="$1" out="$2" attempt=1 delay=5
  while ! curl -sf "${AUTH[@]}" "$url" -o "$out"; do
    if [ "$attempt" -ge 5 ]; then
      echo "error: request failed after $((attempt - 1)) retries: $url" >&2
      return 1
    fi
    echo "note: request failed (rate limit/network?), retry $attempt in ${delay}s: $url" >&2
    sleep "$delay"
    attempt=$((attempt + 1))
    delay=$((delay * 2))
  done
}

if [ ! -d "$TARGET" ]; then
  if [ "$DRY_RUN" -eq 1 ]; then
    TMPROOT="$(mktemp -d)"
  else
    echo "error: target directory does not exist: $TARGET" >&2; exit 1
  fi
else
  TMPROOT="$(mktemp -d "$TARGET/.tck-update.XXXXXX")"
fi
trap 'rm -rf "$TMPROOT"' EXIT

# --- upstream tree (paginated) ---------------------------------------------
TREE="$TMPROOT/tree.jsonl"
: > "$TREE"
page=1
while :; do
  fetch "$API/repository/tree?recursive=true&per_page=500&page=$page" "$TMPROOT/page.json" || exit 2
  batch="$(cat "$TMPROOT/page.json")"
  count="$(jq length <<<"$batch")"
  jq -c '.[]' <<<"$batch" >> "$TREE"
  [ "$count" -lt 500 ] && break
  page=$((page + 1))
done

# --- SCOPE FILTER (fixed) ---------------------------------------------------
# Only tests/block/** and tests/inline/**. tests/preprocessor/** (conditional
# directives, include, ifeval) is out of scope for this project's parser -
# see docs/syntax-coverage.md - and is deliberately NOT vendored.
PATHS="$(jq -r 'select(.type == "blob") | .path' "$TREE" \
  | { grep -E '^tests/(block|inline)/' || true; } | sort)"
[ -n "$PATHS" ] || { echo "error: no in-scope upstream files found" >&2; exit 2; }

# --- pinned commit ----------------------------------------------------------
fetch "$API/repository/branches/$BRANCH" "$TMPROOT/branch.json" || {
  echo "error: GitLab API request failed (branch $BRANCH)" >&2; exit 2; }
BRANCH_JSON="$(cat "$TMPROOT/branch.json")"
SHA="$(jq -r '.commit.id' <<<"$BRANCH_JSON")"
DATE="$(jq -r '.commit.committed_date' <<<"$BRANCH_JSON" | cut -dT -f1)"
[[ "$SHA" =~ ^[0-9a-f]{7,40}$ ]] || { echo "error: invalid SHA from API: $SHA" >&2; exit 2; }

# --- fetch + sync ------------------------------------------------------------
declare -A UPSTREAM
ADDED=(); CHANGED=(); DELETED=()
UNCHANGED=0
n=0
while IFS= read -r path; do
  rel="${path#tests/}"
  UPSTREAM["$rel"]=1
  dest="$TARGET/$rel"
  tmpf="$TMPROOT/f$n"
  fetch "$WEB/-/raw/$SHA/$path" "$tmpf" || exit 2
  status="unchanged"
  if [ ! -f "$dest" ]; then
    status="added"
  elif ! cmp -s "$tmpf" "$dest"; then
    status="changed"
  fi
  case "$status" in
    added)   ADDED+=("$rel") ;;
    changed) CHANGED+=("$rel") ;;
    *)       UNCHANGED=$((UNCHANGED + 1)) ;;
  esac
  if [ "$status" != "unchanged" ] && [ "$DRY_RUN" -eq 0 ]; then
    mkdir -p "$(dirname "$dest")"
    mv "$tmpf" "$dest"
  fi
  n=$((n + 1))
done <<< "$PATHS"

# --- deletions: vendored files upstream no longer has ------------------------
# Scan ONLY <target>/block and <target>/inline - never anything else
# (README.adoc and other content outside the vendored scope stay untouched).
for sub in block inline; do
  [ -d "$TARGET/$sub" ] || continue
  while IFS= read -r -d '' f; do
    rel="${f#"$TARGET"/}"
    [ -n "${UPSTREAM[$rel]:-}" ] || DELETED+=("$rel")
  done < <(find "$TARGET/$sub" -type f -print0)
done
if [ ${#DELETED[@]} -gt 0 ] && [ "$DRY_RUN" -eq 0 ]; then
  for rel in "${DELETED[@]}"; do
    rm -f "$TARGET/$rel"
  done
  # prune directories that became empty (within scope dirs only)
  find "$TARGET/block" "$TARGET/inline" -mindepth 1 -depth -type d -empty -delete 2>/dev/null || true
fi

# --- README provenance update (only when files actually changed) -------------
README_CHANGED=0
if [ ${#ADDED[@]} -gt 0 ] || [ ${#CHANGED[@]} -gt 0 ] || [ ${#DELETED[@]} -gt 0 ]; then
  README="$TARGET/README.adoc"
  PROVENANCE="(inline/ and block/ vendored at commit \`$SHA\`, $DATE)."
  if [ -f "$README" ]; then
    awk -v new="$PROVENANCE" '
      skip && /^License:/ { skip = 0 }
      skip { next }
      /^\(.*vendored at commit/ { print new; skip = 1; next }
      { print }
    ' "$README" > "$TMPROOT/README.adoc"
  else
    {
      echo "= Vendored AsciiDoc TCK tests (subset)"
      echo
      echo "Provenance: $WEB"
      echo "$PROVENANCE"
      echo "License: EPL-2.0 (see the repository LICENSE)."
      echo
      echo "Do not edit these files by hand - they are upstream content. Update via scripts/tck/update-tck.sh."
    } > "$TMPROOT/README.adoc"
  fi
  README_CHANGED=1
  if [ "$DRY_RUN" -eq 0 ]; then
    mv "$TMPROOT/README.adoc" "$README"
  fi
fi

# --- report ------------------------------------------------------------------
echo "== TCK update report =="
echo "upstream: $WEB @ $SHA ($DATE), branch $BRANCH"
echo "target:   $TARGET"
[ "$DRY_RUN" -eq 1 ] && echo "mode:     DRY-RUN (no writes)"
echo "unchanged: $UNCHANGED"
echo
echo "added (${#ADDED[@]}):"
[ ${#ADDED[@]} -gt 0 ] && printf '  %s\n' "${ADDED[@]}" | sort
echo "changed (${#CHANGED[@]}):"
[ ${#CHANGED[@]} -gt 0 ] && printf '  %s\n' "${CHANGED[@]}" | sort
echo "deleted (${#DELETED[@]}):"
[ ${#DELETED[@]} -gt 0 ] && printf '  %s\n' "${DELETED[@]}" | sort
[ "$README_CHANGED" -eq 1 ] && echo "README provenance: would update / updated -> commit $SHA, $DATE"
echo
echo "Jetzt TckStrongPortTest / TckBlockInlinePortTest laufen lassen und neue Faelle klassifizieren."
exit 0