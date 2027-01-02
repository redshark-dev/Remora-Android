# Runs on the phone: sh phone.sh <app> <test> <rounds>. Started by compare.py.
# 1 shell runs all rounds, for the A71 crashes in the many that Macrobenchmark starts (#29).
APP=$1 TEST=$2 ROUNDS=$3
DIR=/data/local/tmp/remora-benchmark
VIDEO='https://www.youtube.com/watch?v=aqz-KE-bpKQ'
SHORT='https://www.youtube.com/shorts/CBpxsRd5u3Y'
RESULT='text="Big Buck Bunny 60fps 4K'
size=$(wm size | tail -1); size=${size##* }
W=${size%x*} H=${size#*x}
MAIN=$(cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER $APP | tail -1)

fail() { echo "$1" >&2; exit 1; }

# A touchscreen of its own: the kernel raises the clocks for it, but not for `input`. It reads from fd 3 and keeps the time itself.
touchscreen() {
    echo '{"id":1,"command":"register","name":"finger","vid":1,"pid":1,"bus":"usb",
        "configuration":[{"type":100,"data":[1,3]},{"type":101,"data":[330]},{"type":103,"data":[47,53,54,57]},{"type":110,"data":[1]}],
        "abs_info":['"$(axis 47 9),$(axis 53 $((W - 1))),$(axis 54 $((H - 1))),$(axis 57 65535)"']}' >&3
    sleep 2
}
axis() { echo '{"code":'$1',"info":{"value":0,"minimum":0,"maximum":'$2',"fuzz":0,"flat":0,"resolution":0}}'; }
inject() { echo '{"id":1,"command":"inject","events":['$1',0,0,0]}' >&3; }
hold() { echo '{"id":1,"command":"delay","duration":'$1'}' >&3; }
down() { inject "3,57,1,1,330,1,3,53,$1,3,54,$2"; }
up() { inject "3,57,-1,1,330,0"; }

tap() { down $X $Y; hold 80; up; }

# <x> <y> <to x> <to y> <steps of 8 ms> <ms of rest afterwards>
swipe() {
    down $1 $2; hold 48
    s=0
    while [ $s -lt $5 ]; do
        s=$((s + 1))
        hold 8; inject "3,53,$(($1 + ($3 - $1) * s / $5)),3,54,$(($2 + ($4 - $2) * s / $5))"
    done
    up; hold $6
}
# <from % of the height> <to %> [steps] [rest]
vertical() { swipe $((W * 3 / 4)) $((H * $1 / 100)) $((W * 3 / 4)) $((H * $2 / 100)) ${3:-15} ${4:-1700}; }
flings() {
    for _ in 1 2 3 4; do vertical $2 $1; done
    for _ in 1 2 3 4; do vertical $1 $2; done
}

# Sets X and Y to the middle of what matches. Only round 0 looks for it, the measured ones remember.
place() {
    N=$((N + 1))
    if [ $ROUND = 0 ]; then
        found= tries=0
        while [ -z "$found" ]; do
            [ $tries = 8 ] && fail "Not on the screen: $1"
            tries=$((tries + 1))
            rm -f $DIR/screen.xml
            uiautomator dump $DIR/screen.xml >/dev/null 2>&1
            found=$(sed 's/></>\n</g' $DIR/screen.xml 2>/dev/null | grep -E -m1 "$1" | sed -E 's/.*bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4/')
        done
        set -- $found
        eval "X$N=$((($1 + $3) / 2)) Y$N=$((($2 + $4) / 2))"
    fi
    eval "X=\$X$N Y=\$Y$N"
}
press() { place "$1"; input tap $X $Y; sleep 1.5; }
# <x> <y> <what>: a tap there shows the controls of the video, of which it presses 1. They are gone again by the time round 0 has found it.
control() {
    input tap $1 $2; sleep 0.5; place "$3"
    [ $ROUND = 0 ] && { sleep 5; input tap $1 $2; sleep 0.5; }
    input tap $X $Y
}

launch() { am start -W --activity-clear-task -n $MAIN >/dev/null; }
view() { am start -W -a android.intent.action.VIEW -d "$1" -p $APP >/dev/null; }
clear_cache() {
    am start --activity-clear-task -a android.settings.APPLICATION_DETAILS_SETTINGS -d package:$APP >/dev/null; sleep 1.5
    press 'text="(Storage|Speicher)'
    press 'text="(Clear cache|Cache leeren)"'
    input keyevent HOME; sleep 0.5
}
search() {
    launch; sleep 3
    [ $APP = io.github.aedev.flow ] && press 'content-desc="(Search|Suche)"'
    press 'class="android.widget.EditText"'
    input text big%sbuck%sbunny%s60fps%s4k%sofficial%sblender%sfoundation; input keyevent ENTER; sleep 4
}
library() { launch; sleep 3; press 'content-desc="Library"'; }
play() { view $VIDEO; sleep 8; }
short() { view $SHORT; sleep 11; }

# Records <s> seconds, of which the caller has all but the first 1.5.
trace() {
    { cat $DIR/trace.cfg; echo "duration_ms: $(($1 * 1000))"; } | perfetto --txt -c - -o /data/misc/perfetto-traces/remora-$TEST-$ROUND.pftrace >/dev/null 2>&1 &
    sleep 1.5
}

round() {
    case $TEST in
        coldStart) setprop perf.drop_caches 3; sleep 1; trace 6; launch ;;
        link) clear_cache; launch; sleep 3; trace 6; view $VIDEO ;;
        list) clear_cache; search; place "$RESULT"; trace 6; tap ;;
        scroll) search; trace 17; flings 25 75 ;;
        scrollUnderMini) search; press "$RESULT"; sleep 5; input keyevent BACK; sleep 1; trace 17; flings 25 75 ;;
        newVideos) library; trace 17; flings 25 75 ;;
        channels) library; press ' channels"'; trace 17; flings 25 75 ;;
        channelPage) library; press ' channels"'; press 'text="CrashCourse"'; sleep 3; trace 17; flings 25 75 ;;
        history) library; press 'content-desc="History"'; trace 17; flings 25 75 ;;
        home) launch; sleep 5; trace 17; flings 25 75 ;;
        # Below the video, which would follow the finger.
        related) play; trace 17; flings 45 85 ;;
        openComments) play; place 'text="Comments"'; trace 6; tap ;;
        comments) play; press 'text="Comments"'; sleep 3; trace 17; flings 45 85 ;;
        landscape)
            play; sleep 8; control $((W / 2)) $((H / 8)) 'content-desc="Fullscreen"'; sleep 6
            trace 7; control $((H / 2)) $((W / 4)) 'text="Big Buck Bunny'; sleep 2
            input keyevent BACK; sleep 1 ;;
        shorts) short; trace 17; flings 25 75 ;;
        # Long enough to turn without any speed.
        nextShort) clear_cache; short; trace 6; vertical 85 20 ;;
        # 5 on and 5 back, 1 each second.
        quickShorts)
            clear_cache; short; trace 15
            for _ in 1 2 3 4 5; do vertical 75 35 15 830; done
            for _ in 1 2 3 4 5; do vertical 35 75 15 830; done ;;
        miniPlayer) search; press "$RESULT"; sleep 5; trace 5; vertical 15 85 62 ;;
        # As after an install, when no shader is stored yet.
        firstMiniPlayer) clear_cache; search; press "$RESULT"; sleep 5; trace 5; vertical 15 85 62 ;;
        # A long swipe queues the video, which writes the whole queue.
        queue)
            search; place "$RESULT"; trace 14
            for _ in 1 2 3; do swipe $((W / 10)) $Y $((W * 9 / 10)) $Y 40 3000; done ;;
        *) fail "Unknown test: $TEST" ;;
    esac
    wait
}

rounds() {
    touchscreen
    ROUND=0
    while [ $ROUND -le $ROUNDS ]; do
        am force-stop $APP; input keyevent HOME; sleep 0.5
        N=0
        round
        ROUND=$((ROUND + 1))
    done
    am force-stop $APP
    echo done
}

exec 4>&1
rounds 3>&1 >&4 | uinput -
