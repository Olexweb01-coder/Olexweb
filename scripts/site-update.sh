#!/usr/bin/env bash
# Brings a new version of the website to this server. The building is done on GitHub (.github/workflows/site-build.yml);
# this fetches the finished build, tries it next to the running site, and switches only if every page that opens now
# also opens in the new version. If anything is wrong, the running site is left alone. Runs by itself every 5 minutes.
#   sudo bash site-update.sh          look for a new version
#   sudo bash site-update.sh back     return to the version before this one
set -euo pipefail
O=${SITE_DIR:-/opt/olexweb}; REPO=${SITE_REPO:-https://github.com/Olexweb01-coder/Olexweb}; FROM=${SITE_FROM:-$REPO/releases/download/site-build}
PORT=${SITE_PORT:-3000}; TRY=${SITE_TRY_PORT:-3001}; U=${SITE_USER:-olexweb}; HERE=$(cd "$(dirname "$0")" && pwd)
say() { echo "$(date -u +%FT%TZ) $*"; }
restart() { if [ -n "${SITE_RESTART:-}" ]; then bash -c "$SITE_RESTART"; else systemctl restart olexweb; fi; }
code() { curl -s -o /dev/null -m 60 -w '%{http_code}' -H "Host: $2" -H 'X-Forwarded-Proto: https' "http://127.0.0.1:$1$3" || true; }
up() { for _ in $(seq 60); do [ "$(code "$1" olexweb.com /robots.txt)" = 200 ] && return 0; sleep 1; done; return 1; }
version() { [[ "$1" =~ ^[0-9a-f]{40}$ ]]; }                    # only ever a full version number, so a delete can't reach anything else
# the main pages, plus every page the running site has saved
pages() { { printf '%s\n' "olexweb.com /" "olexweb.com /tools" "olexweb.com /insights" "olexweb.com /robots.txt" "olexweb.com /sitemap.xml" "meet.olexweb.com /" "meet.olexweb.com /features" "meet.olexweb.com /pricing" "meet.olexweb.com /leaders" "meet.olexweb.com /api/meet?code="
  ( cd "$1/.next/server" && find app route-cache -name '*.html' -printf '%p\n' 2>/dev/null | sed -E 's/\.html$//; s#^route-cache/.*/\$/##; s#^app/##; s#^index$##' | grep -vE '^(meet(/|$)|_|500$|404$)' | sed 's#^#olexweb.com /#' || true ); } | awk '!s[$0]++ && ++n <= 150'; }
worse() { local bad=0 h p a b; while read -r h p; do a=$(awk -v k="$h$p" '$1==k{print $2}' "$2"); case "$a" in 5*|000|404) continue ;; esac; b=$(code "$1" "$h" "$p"); if [ "${b:0:1}" = 5 ] || [ "$b" = 000 ] || { [ "${a:0:1}" = 2 ] && [ "${b:0:1}" != 2 ]; }; then say "  $h$p: $a now, $b in the new version"; bad=$((bad+1)); fi; done; [ $bad = 0 ]; }

cur=$(readlink -f "$O/current")
if [ "${1:-}" = back ]; then
  prev=$(cat "$O/previous" 2>/dev/null || true); [ -n "$prev" ] && [ -d "$prev" ] || { say "STOP: there is no earlier version to go back to."; exit 1; }
  ln -sfn "$prev" "$O/current"; touch "$O/failed-$(basename "$cur")"; restart; up "$PORT" && say "Back on version $(basename "$prev" | cut -c1-7)."; exit
fi
head=$(git ls-remote "$REPO" refs/heads/main | cut -f1)
version "$head" && [ "$head" != "$(basename "$cur")" ] || exit 0
[ ! -f "$O/failed-$head" ] || exit 0                         # a version that failed isn't tried again
W="$O/incoming"; mkdir -p "$W"
curl -fsSL -m 60 -o "$W/$head.sha256" "$FROM/$head.sha256" 2>/dev/null || exit 0     # GitHub is still building it: look again in 5 minutes
say "fetching version ${head:0:7}"
fail() { say "STOP: $1 The site that was running keeps running."; [ "${2:-}" = again ] || touch "$O/failed-$head"; [ -z "${pid:-}" ] || kill "$pid" 2>/dev/null || true; exit 1; }
curl -fsSL -m 900 -o "$W/$head.tar.gz" "$FROM/$head.tar.gz" || fail "the download didn't finish." again
( cd "$W" && sha256sum -c --status "$head.sha256" ) || fail "the download was damaged." again
new="$O/releases/$head"; [ "$new" != "$cur" ] || exit 0
[ ! -d "$new" ] || rm -rf "${O:?}/releases/${head:?}"          # a half-unpacked try from before
mkdir -p "$new"; tar -xzf "$W/$head.tar.gz" -C "$new" --no-same-owner; rm -f "${W:?}/${head:?}.tar.gz" "${W:?}/${head:?}.sha256"
[ "$(cat "$new/SITE_VERSION" 2>/dev/null)" = "$head" ] || fail "that isn't the version it says it is."
node "$HERE/site-pages.mjs" "$new" "$cur" "$O/site.env" || fail "the saved pages couldn't be kept."
ln -sfn "$O/site.env" "$new/.env.production.local"; chown -R "$U:$U" "$new"
# try it next to the running site
list="$W/pages.txt"; was="$W/answers.txt"; pages "$cur" > "$list"
while read -r h p; do echo "$h$p $(code "$PORT" "$h" "$p")"; done < "$list" > "$was"
( cd "$new" && exec runuser -u "$U" -- env HOME="$O" NODE_ENV=production NEXT_TELEMETRY_DISABLED=1 MEET_NUDGES_TICK=off PORT="$TRY" node node_modules/next/dist/bin/next start -p "$TRY" -H 127.0.0.1 ) > "$O/last-try.log" 2>&1 & pid=$!
up "$TRY" || fail "the new version didn't start (details: $O/last-try.log)."
worse "$TRY" "$was" < "$list" || fail "some pages that open now don't open in the new version."
kill "$pid" 2>/dev/null || true; wait "$pid" 2>/dev/null || true; pid=
ln -sfn "$new" "$O/current"; restart
if ! up "$PORT" || ! worse "$PORT" "$was" < "$list"; then ln -sfn "$cur" "$O/current"; restart; up "$PORT" || true; fail "the new version had trouble after the switch, so I went back."; fi
printf '%s\n' "$cur" > "$O/previous"
say "Version ${head:0:7} is live. $(wc -l < "$list") pages checked, before and after the switch."
for d in "$O"/releases/*; do                                 # this version and the one before it stay
  n=$(basename "$d"); version "$n" || continue
  [ "$n" = "$head" ] || [ "$n" = "$(basename "$cur")" ] || rm -rf "${O:?}/releases/${n:?}"
done
