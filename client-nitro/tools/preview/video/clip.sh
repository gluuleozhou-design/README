#!/bin/sh
# clip.sh NAME SCRIPT THEME MODEL [extra args...]  -> /tmp/rec/NAME.mp4 + NAME.snd (own game dir, so parallel runs don't share model.json)
N=$1; S=$2; T=$3; M=$4; shift 4
G=/tmp/pv-$N; rm -rf $G; cp -r /tmp/pv-game $G
cd /home/claude/preview && nice -n 19 java -Dpv.game=$G -cp classes:rt harness.Video script=$S out=/tmp/rec/$N.mp4 sounds=/tmp/rec/$N.snd theme="$T" model=$M scale=3 bg=backdrop.png "$@" > /tmp/rec/$N.out 2>&1
echo "$N exit $?" >> /tmp/rec/done.txt
