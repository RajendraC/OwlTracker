#!/usr/bin/env bash
# Puts the store listing on Google Play with the Play Developer API (v3 "edits"): the app name, short and
# full descriptions from STORE_DIR/listing.txt, and the icon, feature graphic and phone screenshots.
#   play-listing.sh PACKAGE STORE_DIR
# PLAY_TOKEN: a short-lived OAuth access token for the androidpublisher scope. Nothing is stored.
# CONTACT_EMAIL / CONTACT_WEBSITE (optional): the public contact details shown on the listing; unset = left as they are.
# LISTING_TEXT (optional): which text to send: "all" (name, short and full description, the default), "full"
#   (the full description only; the name and short description in Play stay) or "none".
# VIDEO_URL (optional): the preview video's YouTube link; sent as https://www.youtube.com/watch?v=<id>.
# LISTING_LOCALES (optional): "all" (the default) also sends each translated listing in STORE_DIR/<locale>/ (hi-IN/, bn-BD/ (Play has no bn-IN),
#   ta-IN/, ...): its listing.txt (always name and both descriptions), its feature graphic and phone screenshots, the
#   same icon, and the default listing's video. "none" sends only the default language.
# The service account needs Play Console's "Manage store presence" permission for the app.
set -euo pipefail
export LC_ALL=C.UTF-8 # count characters, not bytes (₹, •)

PKG="$1"
DIR="$2"
: "${PLAY_TOKEN:?PLAY_TOKEN is not set}"
API="${PLAY_API:-https://androidpublisher.googleapis.com}"
APP="$API/androidpublisher/v3/applications/$PKG"
UPLOAD="$API/upload/androidpublisher/v3/applications/$PKG"
TEXT="$DIR/listing.txt"

# --- The text: a heading line, then the value (the full description runs to the end of the file)
read_text() { # listing.txt: sets title, short and full
  [ -s "$1" ] || { echo "::error::No listing text at $1"; exit 1; }
  title=$(awk 'f { print; exit } /^APP NAME/ { f = 1 }' "$1")
  short=$(awk 'f { print; exit } /^SHORT DESCRIPTION/ { f = 1 }' "$1")
  full=$(awk 'f { print } /^FULL DESCRIPTION/ { f = 1 }' "$1" | sed -e '/./,$!d')
  check "The app name in $1" "$title" 30
  check "The short description in $1" "$short" 80
  check "The full description in $1" "$full" 4000
}
check() { # name value limit
  [ -n "$2" ] || { echo "::error::$1 is empty"; exit 1; }
  [ "${#2}" -le "$3" ] || { echo "::error::$1 is ${#2} characters; Google Play allows $3"; exit 1; }
}
read_text "$TEXT"
LISTING_LOCALES="${LISTING_LOCALES:-all}"
locales=()
if [ "$LISTING_LOCALES" = all ]; then
  for d in "$DIR"/??-??/; do
    d="${d%/}"
    [ -s "$d/listing.txt" ] || continue
    read_text "$d/listing.txt" # checked before anything is sent
    s=("$d"/phone/*.png)
    [ -e "${s[0]}" ] && [ "${#s[@]}" -ge 2 ] && [ "${#s[@]}" -le 8 ] || { echo "::error::$d/phone needs 2 to 8 screenshots"; exit 1; }
    locales+=("$d")
  done
  read_text "$TEXT"
fi
LISTING_TEXT="${LISTING_TEXT:-all}"
case "$LISTING_TEXT" in all|full|none) ;; *) echo "::error::LISTING_TEXT must be all, full or none, not $LISTING_TEXT"; exit 1 ;; esac

# --- The video: any YouTube link to one video (youtu.be/ID, watch?v=ID&...), sent in the plain form Play asks for
video=""
if [ -n "${VIDEO_URL:-}" ]; then
  id=$(printf '%s' "$VIDEO_URL" | sed -nE 's#^https?://(www\.|m\.)?(youtu\.be/|youtube\.com/watch\?(.*&)?v=|youtube\.com/shorts/)([A-Za-z0-9_-]{11}).*$#\4#p')
  [ -n "$id" ] || { echo "::error::$VIDEO_URL isn't a link to one YouTube video (a playlist or channel link won't do)"; exit 1; }
  video="https://www.youtube.com/watch?v=$id"
fi

# --- The pictures
icon="$DIR/play-icon-512.png"
feature="$DIR/play-feature-graphic-1024x500.png"
shopt -s nullglob
shots=("$DIR"/phone/*.png)
[ -s "$icon" ] || { echo "::error::No icon at $icon"; exit 1; }
[ -s "$feature" ] || { echo "::error::No feature graphic at $feature"; exit 1; }
[ "${#shots[@]}" -ge 2 ] && [ "${#shots[@]}" -le 8 ] || { echo "::error::Google Play needs 2 to 8 phone screenshots; $DIR/phone has ${#shots[@]}"; exit 1; }

ERR="$(mktemp)"
edit=""
cleanup() {
  # An edit that wasn't saved is thrown away, so it can't block the next release.
  if [ -n "$edit" ]; then curl -sS -o /dev/null -X DELETE -H "Authorization: Bearer $PLAY_TOKEN" "$APP/edits/$edit" || true; fi
  rm -f "$ERR"
}
trap cleanup EXIT

# call METHOD URL [curl options...]: prints the response; on an HTTP error saves Google's message in $ERR.
call() {
  local method="$1" url="$2"
  shift 2
  local body code
  body="$(mktemp)"
  code=$(curl -sS -o "$body" -w '%{http_code}' -X "$method" -H "Authorization: Bearer $PLAY_TOKEN" "$@" "$url") || {
    echo "could not reach Google Play" > "$ERR"
    rm -f "$body"
    return 1
  }
  if [ "$code" -ge 300 ]; then
    { jq -r '.error.message // empty' "$body" 2>/dev/null || true; } > "$ERR"
    [ -s "$ERR" ] || head -c 400 "$body" > "$ERR"
    echo " (HTTP $code)" >> "$ERR"
    rm -f "$body"
    return 1
  fi
  cat "$body"
  rm -f "$body"
}

fail() {
  if grep -qiE "permission|HTTP 403" "$ERR"; then
    echo "::error::$1: the Play publishing account isn't allowed to edit the store listing yet. In Play Console → Users and permissions → the play-publisher account → App permissions → Owl Tracker, tick \"Manage store presence\", save, then run this again. ($(tr '\n' ' ' < "$ERR"))"
  else
    echo "::error::$1: $(tr '\n' ' ' < "$ERR")"
  fi
  exit 1
}

edit=$(call POST "$APP/edits" -H "Content-Type: application/json" -d '{}' | jq -r '.id') || fail "Couldn't start a Google Play edit"
[ -n "$edit" ] && [ "$edit" != null ] || { edit=""; echo "::error::Google Play returned no edit id"; exit 1; }

# The listing goes in the app's default language (set when the app was created in Play Console).
lang=$(call GET "$APP/edits/$edit/details" | jq -r '.defaultLanguage // empty') || fail "Couldn't read the app's details"
[ -n "$lang" ] || lang="en-US"

if [ -n "${CONTACT_EMAIL:-}" ]; then
  details=$(jq -n --arg e "$CONTACT_EMAIL" --arg w "${CONTACT_WEBSITE:-}" '{contactEmail: $e} + (if $w == "" then {} else {contactWebsite: $w} end)')
  call PATCH "$APP/edits/$edit/details" -H "Content-Type: application/json" -d "$details" > /dev/null ||
    fail "Google Play didn't accept the contact details"
fi

# PATCH, not PUT: whatever isn't sent (the video when none is given, text left out) stays as it is in Play.
listing=$(jq -cn --arg l "$lang" --arg t "$title" --arg s "$short" --arg f "$full" --arg v "$video" --arg which "$LISTING_TEXT" \
  '{language: $l}
   + (if $which == "all" then {title: $t, shortDescription: $s} else {} end)
   + (if $which != "none" then {fullDescription: $f} else {} end)
   + (if $v != "" then {video: $v} else {} end)')
if [ "$listing" != "{\"language\":\"$lang\"}" ]; then
  call PATCH "$APP/edits/$edit/listings/$lang" -H "Content-Type: application/json" -d "$listing" > /dev/null ||
    fail "Google Play didn't accept the listing text or video"
fi

# Pictures: replace each kind as a whole, in file-name order.
put_images() { # language type file...
  local l="$1" type="$2"
  shift 2
  call DELETE "$APP/edits/$edit/listings/$l/$type" > /dev/null || fail "Couldn't clear the old $type ($l)"
  local f
  for f in "$@"; do
    call POST "$UPLOAD/edits/$edit/listings/$l/$type?uploadType=media" -H "Content-Type: image/png" --data-binary "@$f" > /dev/null ||
      fail "Google Play didn't accept $(basename "$f") as $type ($l)"
  done
}
put_images "$lang" icon "$icon"
put_images "$lang" featureGraphic "$feature"
put_images "$lang" phoneScreenshots "${shots[@]}"

# Translated listings: the whole text, their own pictures, and the same video as the default listing.
sent_locales=()
if [ "${#locales[@]}" -gt 0 ]; then
  locale_video="$video"
  [ -n "$locale_video" ] || locale_video=$(call GET "$APP/edits/$edit/listings/$lang" | jq -r '.video // empty') || fail "Couldn't read the $lang listing"
  for d in "${locales[@]}"; do
    l=$(basename "$d")
    read_text "$d/listing.txt"
    body=$(jq -cn --arg l "$l" --arg t "$title" --arg s "$short" --arg f "$full" --arg v "$locale_video" \
      '{language: $l, title: $t, shortDescription: $s, fullDescription: $f} + (if $v != "" then {video: $v} else {} end)')
    call PUT "$APP/edits/$edit/listings/$l" -H "Content-Type: application/json" -d "$body" > /dev/null ||
      fail "Google Play didn't accept the $l listing"
    f="$d/play-feature-graphic-1024x500.png"
    [ -s "$f" ] || f="$feature"
    s=("$d"/phone/*.png)
    put_images "$l" icon "$icon"
    put_images "$l" featureGraphic "$f"
    put_images "$l" phoneScreenshots "${s[@]}"
    sent_locales+=("$l (${#s[@]} screenshots)")
  done
  read_text "$TEXT"
fi

review=sent
if ! call POST "$APP/edits/$edit:commit" > /dev/null; then
  if grep -qi "changesNotSentForReview" "$ERR"; then
    review=waiting
    call POST "$APP/edits/$edit:commit?changesNotSentForReview=true" > /dev/null || fail "Couldn't save the store listing"
  else
    fail "Couldn't save the store listing"
  fi
fi
edit=""

echo "### Store listing sent to Google Play"
echo ""
case "$LISTING_TEXT" in
  all) echo "- Language **$lang**: **$title**, short description (${#short}/80), full description (${#full}/4000)." ;;
  full) echo "- Language **$lang**: full description (${#full}/4000); the name and short description in Play are kept." ;;
  none) echo "- Language **$lang**: the text in Play is kept." ;;
esac
if [ -n "$video" ]; then echo "- Preview video: $video"; fi
echo "- Icon, feature graphic and ${#shots[@]} phone screenshots."
if [ "${#sent_locales[@]}" -gt 0 ]; then echo "- Translated listings with their own text, feature graphic and screenshots: ${sent_locales[*]}"; fi
if [ -n "${CONTACT_EMAIL:-}" ]; then echo "- Contact email: $CONTACT_EMAIL"; fi
if [ "$review" = waiting ]; then
  echo "- Other changes were waiting, so it isn't sent yet: open Play Console → **Publishing overview** → **Send changes for review**."
fi
