#!/usr/bin/env bash
# Collects VLC with everything it needs into $1, so the app runs on systems without VLC. Run as root in debian:bookworm:
# old enough for most systems, and its VLC gets updates. Ubuntu 22.04 has 3.0.16, which crashes when ASS subtitles stop.
set -euo pipefail
OUT="$1"
LIB=/usr/lib/x86_64-linux-gnu
apt-get update -q
apt-get install -yq --no-install-recommends vlc-bin vlc-plugin-base patchelf
rm -rf "$OUT"; mkdir -p "$OUT/vlc"
# Without a version in the name: JNA then takes this one at once. Otherwise it picks the highest version it finds, and
# that can be the system's own VLC, which on Fedora has no subtitles.
cp -L "$LIB/libvlc.so.5" "$OUT/libvlc.so"
cp -L "$LIB/libvlccore.so.9" "$OUT/libvlccore.so.9"
cp -rL "$LIB/vlc/plugins" "$OUT/vlc/plugins"
rm -rf "$OUT"/vlc/plugins/{gui,visualization,services_discovery,stream_out,control,lua,plugins.dat} "$OUT"/vlc/plugins/access/*{dvd,bluray,dtv,v4l2,smb,sftp,vnc,rdp}*
# Must come from the user's own system: the C library, graphics and sound drivers, X11.
SYSTEM='^(ld-linux|linux-vdso|libc|libm|libdl|libpthread|librt|libresolv|libutil|libstdc\+\+|libgcc_s|libGL|libGLX|libEGL|libGLESv2|libGLdispatch|libOpenGL|libdrm|libgbm|libva|libva-.*|libvdpau|libX.*|libxcb|libxcb-(dri|glx|present|sync).*|libwayland.*|libasound|libpulse|libpulse-.*|libpulsecommon.*|libjack|libfontconfig|libfreetype|libz|libexpat|libdbus-1|libsystemd|libudev|libselinux|libcom_err|libkrb5.*|libgssapi.*|libk5.*)\.so'
find "$OUT" -name '*.so*' -type f -print0 | xargs -0 -n1 ldd 2>/dev/null | awk '$2 == "=>" && $3 ~ /^\// {print $1, $3}' | sort -u |
while read -r NAME FILE; do
    [[ "$NAME" =~ $SYSTEM ]] && continue
    [ -e "$OUT/$NAME" ] || cp -L "$FILE" "$OUT/$NAME"
done
for F in "$OUT"/*.so*; do patchelf --set-rpath '$ORIGIN' "$F"; done
find "$OUT/vlc/plugins" -name '*.so' -exec patchelf --set-rpath '$ORIGIN/../../..' {} +
# The licence of every package that something came from.
mkdir -p "$OUT/licences"
{ echo "$LIB/libvlc.so.5"; echo "$LIB/libvlccore.so.9"; dpkg -L vlc-plugin-base | grep '\.so$'; for F in "$OUT"/*.so*; do ls "$LIB/$(basename "$F")" "/lib/x86_64-linux-gnu/$(basename "$F")" 2>/dev/null || true; done; } |
    # Debian knows some files by one of the two paths only, and complains about the other.
    sort -u | { xargs dpkg -S 2>/dev/null || true; } | cut -d: -f1 | sort -u |
while read -r PACKAGE; do cp -L "/usr/share/doc/$PACKAGE/copyright" "$OUT/licences/$PACKAGE.txt"; done
ls "$OUT/licences" | wc -l
chmod -R a+rwX "$OUT"
du -sh "$OUT"; ls "$OUT" | wc -l
