#!/bin/sh
# Oxygen Island music helper for Linux: reads the active MPRIS player over D-Bus.
# Usage: sh mpris.sh [-ArtOut <file>]
# Same contract as smtc.ps1: when a player is Playing, print one base64 line of UTF-8 JSON
#   {"title":..,"artist":..,"album":..,"source":..,"art":..}
# where "art" is a local image path (or empty). Exit 0 with no output when nothing is playing;
# exit 2 when neither playerctl nor gdbus is available (host stops polling).

ART_OUT=""
while [ $# -gt 0 ]; do
    case "$1" in
        -ArtOut)
            ART_OUT="$2"
            shift 2
            ;;
        *)
            shift
            ;;
    esac
done

json_escape() {
    printf '%s' "$1" \
        | tr -d '\000-\010\013\014\016-\037' \
        | tr '\n\r\t' '   ' \
        | sed -e 's/\\/\\\\/g' -e 's/"/\\"/g'
}

emit_track() {
    # $1 title, $2 artist, $3 album, $4 source, $5 art path
    T=$(json_escape "$1")
    A=$(json_escape "$2")
    AL=$(json_escape "$3")
    S=$(json_escape "$4")
    R=$(json_escape "$5")
    JSON=$(printf '{"title":"%s","artist":"%s","album":"%s","source":"%s","art":"%s"}' "$T" "$A" "$AL" "$S" "$R")
    printf '%s' "$JSON" | base64 | tr -d '\r\n'
    exit 0
}

resolve_art() {
    # $1 artUrl -> echoes a local path when the artwork could be copied/downloaded into ART_OUT
    url="$1"
    [ -n "$url" ] || return 0
    [ -n "$ART_OUT" ] || return 0
    case "$url" in
        file://*)
            path=${url#file://}
            path=$(printf '%s' "$path" | sed -e 's/%20/ /g' -e 's/%23/#/g' -e 's/%25/%/g')
            if [ -f "$path" ] && cp -f "$path" "$ART_OUT" 2>/dev/null; then
                printf '%s' "$ART_OUT"
            fi
            ;;
        http://*|https://*)
            if command -v curl >/dev/null 2>&1; then
                if curl -fsSL --max-time 2 -o "$ART_OUT" "$url" 2>/dev/null; then
                    printf '%s' "$ART_OUT"
                fi
            elif command -v wget >/dev/null 2>&1; then
                if wget -q -T 2 -O "$ART_OUT" "$url" 2>/dev/null; then
                    printf '%s' "$ART_OUT"
                fi
            fi
            ;;
    esac
}

if command -v playerctl >/dev/null 2>&1; then
    PLAYER=$(playerctl -l 2>/dev/null | head -n 1)
    if [ -n "$PLAYER" ]; then
        STATUS=$(playerctl -p "$PLAYER" status 2>/dev/null | head -n 1)
        if [ "$STATUS" = "Playing" ]; then
            TITLE=$(playerctl -p "$PLAYER" metadata xesam:title 2>/dev/null)
            SRC=${PLAYER%%.instance*}
            [ -n "$TITLE" ] || TITLE="$SRC"
            if [ -n "$TITLE" ]; then
                ARTIST=$(playerctl -p "$PLAYER" metadata xesam:artist 2>/dev/null | tr '\n' ',' | sed -e 's/^,*//' -e 's/,*$//' -e 's/,,*/, /g')
                ALBUM=$(playerctl -p "$PLAYER" metadata xesam:album 2>/dev/null | head -n 1)
                ARTURL=$(playerctl -p "$PLAYER" metadata mpris:artUrl 2>/dev/null | head -n 1)
                ART=$(resolve_art "$ARTURL")
                emit_track "$TITLE" "$ARTIST" "$ALBUM" "$SRC" "$ART"
            fi
        fi
    fi
    exit 0
fi

if command -v gdbus >/dev/null 2>&1; then
    NAMES=$(gdbus call --session --dest org.freedesktop.DBus \
        --object-path /org/freedesktop/DBus \
        --method org.freedesktop.DBus.ListNames 2>/dev/null \
        | grep -o "org\.mpris\.MediaPlayer2\.[A-Za-z0-9_.-]*" | sort -u)
    [ -n "$NAMES" ] || exit 0

    gvariant_str() {
        # $1 gvariant text, $2 metadata key -> string value
        printf '%s\n' "$1" | awk -v key="$2" '
        {
            pat = "\047" key "\047: <\047"
            i = index($0, pat)
            if (i == 0) { print ""; exit }
            s = substr($0, i + length(pat))
            out = ""
            n = length(s)
            for (j = 1; j <= n; j++) {
                c = substr(s, j, 1)
                if (c == "\\" && j < n) {
                    j++
                    c2 = substr(s, j, 1)
                    if (c2 == "n" || c2 == "t" || c2 == "r") out = out " "
                    else out = out c2
                } else if (c == "\047") {
                    break
                } else {
                    out = out c
                }
            }
            print out
        }'
    }

    gvariant_artist() {
        # $1 gvariant text -> xesam:artist array joined with ", "
        printf '%s\n' "$1" | awk '
        {
            pat = "\047xesam:artist\047: <["
            i = index($0, pat)
            if (i == 0) { print ""; exit }
            s = substr($0, i + length(pat))
            out = ""
            cur = ""
            inq = 0
            n = length(s)
            for (j = 1; j <= n; j++) {
                c = substr(s, j, 1)
                if (inq) {
                    if (c == "\\" && j < n) {
                        j++
                        cur = cur substr(s, j, 1)
                    } else if (c == "\047") {
                        out = (out == "" ? cur : out ", " cur)
                        cur = ""
                        inq = 0
                    } else {
                        cur = cur c
                    }
                } else if (c == "\047") {
                    inq = 1
                    cur = ""
                } else if (c == "]") {
                    break
                }
            }
            print out
        }'
    }

    for NAME in $NAMES; do
        STATUS=$(gdbus call --session --dest "$NAME" --object-path /org/mpris/MediaPlayer2 \
            --method org.freedesktop.DBus.Properties.Get org.mpris.MediaPlayer2.Player PlaybackStatus 2>/dev/null)
        case "$STATUS" in
            *"'Playing'"*) ;;
            *) continue ;;
        esac
        META=$(gdbus call --session --dest "$NAME" --object-path /org/mpris/MediaPlayer2 \
            --method org.freedesktop.DBus.Properties.Get org.mpris.MediaPlayer2.Player Metadata 2>/dev/null)
        SRC=${NAME#org.mpris.MediaPlayer2.}
        SRC=${SRC%%.instance*}
        TITLE=$(gvariant_str "$META" "xesam:title")
        [ -n "$TITLE" ] || TITLE="$SRC"
        [ -n "$TITLE" ] || exit 0
        ARTIST=$(gvariant_artist "$META")
        ALBUM=$(gvariant_str "$META" "xesam:album")
        ARTURL=$(gvariant_str "$META" "mpris:artUrl")
        ART=$(resolve_art "$ARTURL")
        emit_track "$TITLE" "$ARTIST" "$ALBUM" "$SRC" "$ART"
    done
    exit 0
fi

exit 2
