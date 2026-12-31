#!/usr/bin/env bash
# Puts the finished app folder $1 into one file $2 that runs without installing.
set -euo pipefail
APP=$(realpath "$1"); OUT=$(realpath -m "$2"); HERE=$(dirname "$(realpath "$0")")/..
WORK=$(mktemp -d); cd "$WORK"
get() { curl -sSfL --retry 3 -o "$1" "$2"; echo "$3  $1" | sha256sum -c -; }
get tool https://github.com/AppImage/appimagetool/releases/download/1.9.1/appimagetool-x86_64.AppImage \
    ed4ce84f0d9caff66f50bcca6ff6f35aae54ce8135408b3fa33abfc3cb384eb0
get runtime https://github.com/AppImage/type2-runtime/releases/download/20251108/runtime-x86_64 \
    2fca8b443c92510f1483a883f60061ad09b46b978b2631c807cd873a47ec260d
chmod +x tool
mkdir dir
cp -r "$APP" dir/Dutchman
install -m 755 "$HERE/installer/AppRun" dir/AppRun
cp "$HERE/installer/dutchman.desktop" dir/
cp "$HERE/icons/dutchman.png" dir/
ln -s dutchman.png dir/.DirIcon
ARCH=x86_64 ./tool --appimage-extract-and-run --no-appstream --runtime-file runtime dir "$OUT"
rm -rf "$WORK"
ls -lh "$OUT"
