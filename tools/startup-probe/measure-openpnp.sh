#!/bin/sh
set -eu
if [ "$#" -ne 1 ] || [ ! -x "$1" ]; then
    echo 'Usage: sh measure-openpnp.sh /path/to/OpenPnP-launcher' >&2
    exit 1
fi
dir=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
id=$$-$(date +%s)
report="$dir/startup-$id.txt"
marker="$dir/startup-$id.marker"
test -f "$dir/startup-probe.jar" && test -w "$dir" || exit 1
test ! -e "$report" && test ! -e "$marker" || exit 1
printf 'Report: %s\n' "$report"
( set -C; : > "$marker" )
trap 'rm -f "$marker"' EXIT
"$1" "-J-javaagent:$dir/startup-probe.jar=$id"
