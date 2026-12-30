#!/bin/bash
# For the build server: opens the PC app on a screen of its own, walks through it, and prints small pictures as text.
APP=$1
(sudo apt-get update -q; sudo apt-get install -yq xvfb xdotool openbox imagemagick) >/dev/null 2>&1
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
click() { xdotool mousemove "$1" "$2" click 1; }
sleep 15; xdotool search --name '^Dutchman$' windowmove 0 0
shot home 5
xdotool mousemove 640 640; sleep 1; shot row-arrows 1
click 1255 640; shot row-moved 2
click 60 330; shot anime 6
click 60 160; sleep 2; click 200 400; sleep 1
xdotool mousemove 640 640 click --repeat 10 5; shot scrolled 3
xdotool click --repeat 15 4; sleep 1; click 300 640; shot details 7
click 190 411; shot sources 20
xdotool key Escape; shot sheet-closed 2
xdotool click 8; shot mouse-back-home 2
click 1194 63; sleep 2; xdotool type --delay 60 "black sails"; shot search 6
xdotool key Escape; sleep 1; click 60 205; sleep 6; click 170 640; shot show-small 9
xdotool search --name '^Dutchman$' windowsize 1910 1040; shot show 4
click 600 60; shot show-more 4
xdotool key Escape; sleep 1
open_result() { click 1820 63; sleep 2; xdotool type --delay 60 "$1"; sleep 7; click 90 "$2"; }
leave() { xdotool key Escape; sleep 1; xdotool key Escape; sleep 1; }
open_result "adventure time" 290; shot adventure-time 9; click 600 60; shot adventure-time-more 4; click 485 60
xdotool search --name '^Dutchman$' windowsize 800 1040; shot upright 4
xdotool search --name '^Dutchman$' windowsize 412 900; shot narrow 4
xdotool search --name '^Dutchman$' windowsize 1910 1040; sleep 2; leave
open_result "jujutsu kaisen" 604; shot jujutsu 9; leave
open_result "one piece" 604; shot one-piece 9; leave
open_result "Battle Spirits Zekkai" 290; shot no-pictures 9; leave
cut -c1-300 app.txt | head -80
ls "$XDG_DATA_HOME/dutchman"
kill -0 $PID || { echo "The app has closed"; exit 1; }
# The build server has no graphics card, which costs one harmless error.
if grep "Exception" app.txt | grep -v RenderException; then grep -A15 -m5 "Exception" app.txt; exit 1; fi
echo "Taking the app down the hard way: the next start must have the report"
kill -SEGV $PID; sleep 5
"$APP" > app2.txt 2>&1 & PID=$!
sleep 10; cd "$XDG_DATA_HOME/dutchman/logs"
head -c 3000 dutchman.log
grep -A3 "Java's report" dutchman-previous.log && grep -q SIGSEGV dutchman-previous.log || { echo "No crash report"; exit 1; }
kill $PID
