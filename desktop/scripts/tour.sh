#!/bin/bash
# For the build server: opens the PC app on a screen of its own, walks through it, and prints small pictures as text.
APP=$1
(sudo apt-get update -q; sudo apt-get install -yq xvfb xdotool x11-utils wmctrl openbox imagemagick ffmpeg) >/dev/null 2>&1
export DISPLAY=:9 XDG_DATA_HOME=$(mktemp -d) XDG_CACHE_HOME=$(mktemp -d)
Xvfb :9 -screen 0 1920x1080x24 >/dev/null 2>&1 &
sleep 1; openbox >/dev/null 2>&1 &
sleep 1; "$APP" > app.txt 2>&1 &
PID=$!
shot() {
  sleep "$2"
  import -window root shot.png && convert shot.png -resize 1400x -quality 55 shot.jpg
  echo "SHOT $1 $(base64 -w0 shot.jpg)"
}
# Closes the window as a viewer would: the app must then be gone, by itself.
close() {
  wmctrl -F -c Dutchman # presses its close button; xdotool would only destroy the window
  for _ in $(seq 1 40); do kill -0 $PID 2>/dev/null || break; sleep 0.1; done
  if kill -0 $PID 2>/dev/null; then sleep 3; cut -c1-200 "$XDG_DATA_HOME/dutchman/logs/dutchman.log" | grep -A400 "Did not close"; echo "::error::It stayed open after closing"; exit 1; fi
  echo "Closed"; ps -e -o pid,etimes,args | grep -i "[d]utchman" | grep -v tour.sh || true
}
click() { xdotool mousemove "$1" "$2"; sleep 0.6; xdotool click 1; }
sleep 15; xdotool search --name '^Dutchman$' windowmove 0 0
shot home 5
open_result() { click "$SEARCH" 63; sleep 2; xdotool type --delay 60 "$1"; sleep 7; click 90 "$2"; }
leave() { xdotool key Escape; sleep 1; xdotool key Escape; sleep 1; }
SEARCH=1194
xdotool mousemove 640 640; sleep 1; click 1255 640; shot rows 2
click 300 640; sleep 7; click 190 411; shot sources 20
xdotool key Escape; sleep 1; xdotool click 8; sleep 1
xdotool search --name '^Dutchman$' windowsize 1910 1040; SEARCH=1820; sleep 2
open_result "adventure time" 290; shot adventure-time 9
xdotool search --name '^Dutchman$' windowsize 800 1040; shot upright 4
xdotool search --name '^Dutchman$' windowsize 1910 1040; sleep 2; leave
click 1868 63; shot settings 3; xdotool key Escape; sleep 1
# Sintel, a free film by the Blender Foundation (CC BY), from peers.
open_result "sintel" 290; sleep 9; click 190 463; shot film-sources 20
click 960 319; shot film-starting 4
for _ in $(seq 1 40); do grep -q "First picture" app.txt && break; sleep 3; done
sleep 5; xdotool mousemove 900 500; shot film-playing 1
xdotool key Right; sleep 1; xdotool key Right; shot film-skipped 8
xdotool key f; shot film-full-screen 4
xdotool key Escape; sleep 2; xdotool mousemove 800 600; shot film-window 1; xdotool mousemove 1852 1009; sleep 1; xdotool click 1; shot film-full-by-button 3; xdotool key Escape; sleep 2
for X in 800 830 860; do xdotool mousemove $X 600; sleep 0.2; done; click 960 969; shot film-middle 40
xdotool key Escape; shot film-left 3
xdotool key Escape; sleep 1; xdotool key Escape; sleep 1; xdotool key Escape; shot continue 3
grep -v 'ALSA lib' app.txt | cut -c1-300 | head -150
ls "$XDG_DATA_HOME/dutchman"
kill -0 $PID || { echo "The app has closed"; exit 1; }
# The build server has no graphics card, which costs one harmless error.
if grep "Exception" app.txt | grep -vE "RenderException|WARN Update"; then grep -A15 -m5 "Exception" app.txt; exit 1; fi
close

echo "A file of our own, with styled subtitles"
for P in "$(dirname "$APP")"/../lib/app/resources/vlc/vlc/plugins/{codec/libass_plugin.so,text_renderer/libfreetype_plugin.so,video_chroma/libswscale_plugin.so,spu/*.so}; do echo "PLUGIN $(basename $P) $(ldd $P | grep "not found" | tr "\n" " ")"; done
ldconfig -p | grep -E "libfribidi|libfontconfig|libharfbuzz|libfreetype" ; fc-list | wc -l
cat > styled.ass <<'END'
[Script Info]
ScriptType: v4.00+
PlayResX: 1920
PlayResY: 1080
[V4+ Styles]
Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding
Style: Main,DejaVu Sans,64,&H00FFFFFF,&H000000FF,&H00202020,&H80000000,1,0,0,0,100,100,0,0,1,4,2,2,60,60,60,1
Style: Sign,DejaVu Serif,90,&H004EC1F2,&H000000FF,&H00182040,&H80000000,1,1,0,0,100,100,0,0,1,5,0,8,60,60,60,1
[Events]
Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
Dialogue: 0,0:00:00.00,0:01:00.00,Main,,0,0,0,,White text at the bottom
Dialogue: 0,0:00:01.00,0:01:00.00,Sign,,0,0,0,,{\\frz8}Gold and tilted
END
ffmpeg -loglevel error -f lavfi -i testsrc2=size=1920x1080:rate=24:duration=60 -f lavfi -i sine=duration=60 -i styled.ass -map 0:v -map 1:a -map 2:s -c:v libx264 -preset ultrafast -pix_fmt yuv420p -c:a aac -c:s copy -metadata:s:s:0 language=eng "my video.mkv"
"$APP" "my video.mkv" > app3.txt 2>&1 & PID=$!
sleep 12; xdotool search --name '^Dutchman$' windowmove 0 0; xdotool mousemove 500 400; shot own-file 2
xdotool key s; shot own-file-subtitles 2
where() { xdotool search --name '^Dutchman$' getwindowgeometry --shell | grep -E "WIDTH|HEIGHT|^X|^Y" | tr "\n" " "; }
BIG=$(where); xdotool key p; sleep 3; echo "Small window: $(where)"; for M in 1600 1620 1650; do xdotool mousemove $M 880; sleep 0.2; done; shot mini 0.5
xprop -id "$(xdotool search --name '^Dutchman$' | tail -1)" _NET_WM_STATE | grep ABOVE || { echo "::error::The small window is not on top"; exit 1; }
xdotool key p; sleep 3; echo "Big again: $(where), was $BIG"; shot mini-left 1; [ "$(where)" = "$BIG" ] || { echo "::error::The window did not come back as it was"; exit 1; }
xdotool key f; sleep 3; xdotool key p; sleep 3; shot mini-from-full 0; xdotool key Escape; sleep 3; shot mini-to-full 0; xdotool key Escape; sleep 3; echo "After full screen: $(where)"
xdotool mousemove 500 400; sleep 1
xdotool mousemove 1100 740; sleep 2; click 1112 750; shot own-file-panel 2; xdotool key Escape; sleep 1
xdotool key Up; xdotool key Down; shot own-file-volume 0.4
click 1140 750; sleep 1; click 1166 750; shot own-file-settings 2; xdotool key Escape; sleep 1
click 700 400; sleep 1; shot own-file-paused 1
shot own-file-still-paused 4
xdotool key space; sleep 1; for _ in 1 2 3 4 5 6; do xdotool key Right; sleep 0.5; done; shot own-file-near-end 0; sleep 4; xdotool key Right; shot own-file-end 3
xdotool key space; shot own-file-again 5
xdotool key Escape; shot own-file-left 2
click 170 640; shot continue-details 9
click 190 463; for _ in $(seq 1 30); do sleep 2; grep -q "State READY" app3.txt && break; done; shot resume-question 4
# The gold ring is on nothing yet: Enter does nothing, the button does.
click 760 440; shot resumed 8
# Back to the start: only its first seconds are there, the rest must be fetched before they run out.
for X in 400 420 440; do xdotool mousemove $X 600; sleep 0.2; done; click 30 710; shot jumped-to-start 3; sleep 15; shot jumped-later 0; sleep 10; shot jumped-last 0
grep -hE "Back at the start|Seek to piece|Seek target|State STALLED" app3.txt | tail -8
xdotool key Escape; sleep 2
grep -v 'ALSA lib' app3.txt | cut -c1-300 | head -120
if grep "Exception" app3.txt | grep -vE "RenderException|WARN Update"; then exit 1; fi
close
"$APP" > app.txt 2>&1 & PID=$!; sleep 15
xdotool search --name '^Dutchman$' windowmove 0 0; sleep 1; xdotool mousemove 170 640; shot remove-cross 2
xdotool click 3; shot remove-menu 2; xdotool key Escape; sleep 1
click 223 535; shot removed 2
click 40 283; shot anime 8
xdotool search --name '^Dutchman$' windowsize 1910 1040; sleep 2; click 1820 63; sleep 2; xdotool type --delay 60 naruto; shot naruto-search 7; click 90 290; shot naruto 14; grep -h Filler app.txt

xdotool key Escape; sleep 1; xdotool key Escape; sleep 1; click 1868 63; sleep 2; xdotool mousemove 900 700; xdotool click --repeat 12 --delay 120 5; shot settings-transfer 2

echo "Taking the app down the hard way: the next start must have the report"
kill -SEGV $PID; sleep 5
"$APP" > app2.txt 2>&1 & PID=$!
sleep 12; xdotool search --name '^Dutchman$' windowmove 0 0; click 40 283; shot anime-saved 0.3; sleep 6; grep -h -E "AniList|AnimeHttp" app.txt app2.txt
cd "$XDG_DATA_HOME/dutchman/logs"
head -c 3000 dutchman.log
grep -A3 "Java's report" dutchman-previous.log && grep -q SIGSEGV dutchman-previous.log || { echo "No crash report"; exit 1; }
kill $PID
