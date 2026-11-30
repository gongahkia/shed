#!/usr/bin/env sh
# select a private application-class archive; unsupported/unwritable caches skip silently
set -eu
umask 077
export LC_ALL=C
[ "$(uname -s)" = Linux ] || exit 1
java=$(readlink -f -- "$1") || exit 1
jar=$(readlink -f -- "$2") || exit 1
metadata=$(stat -Lc '%d:%i:%s:%y:%z' -- "$java" "$jar") || exit 1
identity=$(printf '%s\n' "$java" "$jar" "$metadata" | cksum) || exit 1
key=$(printf '%s\n' "$identity" | awk '{print $1 "-" $2}')
base=${XDG_CACHE_HOME:-${HOME:-}/.cache}
case "$base" in /*) ;; *) exit 1 ;; esac
cache="$base/shed/cds"
[ ! -L "$base/shed" ] || exit 1
[ ! -L "$cache" ] || exit 1
mkdir -p -- "$cache" || exit 1
uid=$(id -u)
case "$(stat -c '%u:%a' -- "$base/shed")" in "$uid:700"|"$uid:755") ;; *) exit 1 ;; esac
[ "$(stat -c '%u:%a' -- "$cache")" = "$uid:700" ] || exit 1
supported="$cache/$key.supported"
if [ ! -f "$supported" ] || [ -L "$supported" ]; then
    # check this JVM once per identity; unsupported Java 21 implementations keep plain startup
    "$java" -Xshare:auto "-XX:SharedArchiveFile=$cache/$key-probe.jsa" \
        -XX:+AutoCreateSharedArchive -XX:-AutoCreateSharedArchive -version >/dev/null 2>&1 || exit 1
    [ ! -L "$supported" ] || exit 1
    : > "$supported"
fi
for archive in "$cache/$key-"*.jsa; do
    [ -f "$archive" ] && [ -r "$archive" ] && [ -s "$archive" ] && [ ! -L "$archive" ] || continue
    [ "$(stat -c %u -- "$archive")" = "$uid" ] || continue
    printf '%s\n' "$archive"
    exit 0
done
# keep a few previous builds; only our numeric archive names are eligible
find "$cache" -maxdepth 1 -type f -name '[0-9]*.jsa' -printf '%T@ %f\n' |
    sort -nr | tail -n +4 | while read -r timestamp name; do
        stem=${name%.jsa}
        case "$stem" in ''|*[!0-9-]*|-*) continue ;; esac
        archive="$cache/$name"
        if [ ! -L "$archive" ] && [ "$(stat -c %u -- "$archive")" = "$uid" ]; then
            rm -f -- "$archive" "$cache/${stem%-*}.supported"
        fi
    done
# concurrent first launches train distinct files; the JVM writes only on normal exit
printf '%s\n' "$cache/$key-$$.jsa"
