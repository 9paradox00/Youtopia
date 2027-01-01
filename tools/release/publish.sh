#!/bin/bash
# Puts a new version out for the installed apps to update themselves to.
#   tools/release/publish.sh 0.3.0 notes-ru.txt notes-en.txt
# The notes are shown to the user, in Russian or in English. The version's number goes up by one in app/build.gradle.kts, which is committed.
# The APK goes to the public repository with nothing but releases, the code stays where it is.
set -euo pipefail
repo=9paradox00/Youtopia-releases
name=${1:?version, like 0.3.0}
notes_ru=$(realpath "${2:?file with the notes in Russian}")
notes_en=$(realpath "${3:?file with the notes in English}")
cd "$(dirname "$(readlink -f "$0")")/../.."

[[ $name =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || { echo "Not a version: $name" >&2; exit 1; }
for notes in "$notes_ru" "$notes_en"; do [ -s "$notes" ] || { echo "No notes in $notes" >&2; exit 1; }; done
[ -z "$(git status --porcelain)" ] || { echo "Commit the changes first" >&2; exit 1; }
if gh release view "v$name" --repo "$repo" >/dev/null 2>&1; then echo "$name is out already" >&2; exit 1; fi

# Nothing goes out untested. What has to reach YouTube is run on demand, see README.
if ! ./gradlew -q :app:testDebugUnitTest :app:lintRelease; then echo "The tests or Lint have failed, nothing is published" >&2; exit 1; fi

gradle=app/build.gradle.kts
current=$(sed -n 's/.*versionName = "\(.*\)"/\1/p' $gradle)
code=$(sed -n 's/.*versionCode = //p' $gradle)
# Already there if publishing it has failed halfway.
if [ "$current" != "$name" ]; then
    code=$((code + 1))
    # The ending has to be there for the sed of a Mac.
    sed -i.old "s/versionCode = .*/versionCode = $code/; s/versionName = .*/versionName = \"$name\"/" $gradle
    rm $gradle.old
fi

work=$(mktemp -d)
trap 'rm -r "$work"' EXIT
if ! tools/release/release.sh "$work/Youtopia.apk"; then git checkout -- $gradle; exit 1; fi
if [ -n "$(git status --porcelain)" ]; then
    git commit -qm "Version $name" -- $gradle
fi

# Those with one of the last versions only download what has changed since.
mkdir "$work/patches"
for tag in $(gh release list --repo "$repo" --exclude-drafts --limit 6 --json tagName --jq '.[].tagName'); do
    old=$work/old-$tag
    gh release download "$tag" --repo "$repo" --dir "$old" --pattern Youtopia.apk --pattern version.json
    from=$(python3 -I -c 'import json, sys; print(json.load(open(sys.argv[1]))["versionCode"])' "$old/version.json")
    java tools/release/MakePatch.java "$old/Youtopia.apk" "$work/Youtopia.apk" "$work/patches/from-$from.patch"
done
ls -l "$work/patches"

# On GitHub, and in versions up to 1.0.1, they are one below the other.
{ cat "$notes_en"; echo; cat "$notes_ru"; } > "$work/notes.txt"
python3 -I - "$work" "$code" "$name" "$notes_ru" "$notes_en" <<'PY'
import json, os, re, sys
work, code, name, ru, en = sys.argv[1:]
text = lambda file: open(file, encoding="utf-8").read().strip()
version = dict(versionCode=int(code), versionName=name, sizeBytes=os.path.getsize(f"{work}/Youtopia.apk"),
               notes=text(f"{work}/notes.txt"), notesByLanguage=dict(ru=text(ru), en=text(en)),
               profileSizeBytes=os.path.getsize(f"{work}/Youtopia.dm"),
               patches=[dict([("from", int(re.search(r"\d+", file)[0])), ("sizeBytes", os.path.getsize(f"{work}/patches/{file}"))])
                        for file in sorted(os.listdir(f"{work}/patches"))])
json.dump(version, open(f"{work}/version.json", "w", encoding="utf-8"), ensure_ascii=False, indent=2)
PY
# It's a draft until all the files are there.
gh release create "v$name" "$work/Youtopia.apk" "$work/Youtopia.dm" "$work/version.json" "$work"/patches/*.patch --repo "$repo" --title "Youtopia $name" --notes-file "$work/notes.txt" --latest

# The licences are told of there as well.
git clone -q --depth 1 "https://github.com/$repo" "$work/public"
if ! cmp -s NOTICE "$work/public/NOTICE"; then
    cp NOTICE "$work/public/NOTICE"
    git -C "$work/public" -c user.name="$(git config user.name)" -c user.email="$(git config user.email)" commit -qm "Update the notices" NOTICE
    git -C "$work/public" push -q
fi

# As the app asks for them. GitHub takes a little while to show the new one as the latest.
address="https://github.com/$repo/releases"
for i in $(seq 12); do
    if curl -sfL "$address/latest/download/version.json" | cmp -s - "$work/version.json"; then break; fi
    [ "$i" = 12 ] && { echo "The latest release isn't $name yet, check it in a while" >&2; exit 1; }
    sleep 5
done
curl -sfL "$address/download/v$name/Youtopia.apk" | cmp - "$work/Youtopia.apk"
curl -sfL "$address/download/v$name/Youtopia.dm" | cmp - "$work/Youtopia.dm"
for patch in "$work"/patches/*.patch; do curl -sfL "$address/download/v$name/${patch##*/}" | cmp - "$patch"; done
echo "$name ($code) is out"
