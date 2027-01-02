#!/usr/bin/env python3
"""Measures an installed app on a phone. Needs adb and trace_processor_shell (`nix develop .#benchmark`)."""

import argparse
import csv
import statistics
import subprocess
import sys
from pathlib import Path

HERE = Path(__file__).parent
PHONE = "/data/local/tmp/remora-benchmark"

CONFIG = """
buffers { size_kb: 131072 }
data_sources { config { name: "linux.process_stats" process_stats_config { scan_all_processes_on_start: true proc_stats_poll_ms: 1000 proc_stats_cache_ttl_ms: 1000 } } }
data_sources { config { name: "android.surfaceflinger.frametimeline" } }
data_sources { config { name: "linux.ftrace" ftrace_config {
    atrace_categories: "gfx" atrace_categories: "view" atrace_categories: "input" atrace_categories: "am" atrace_categories: "wm" atrace_categories: "database"
    ftrace_events: "task/task_newtask" ftrace_events: "task/task_rename"
    atrace_apps: "APP"
    buffer_size_kb: 16384 drain_period_ms: 500
} } }
"""

TABLES = """
CREATE PERFETTO VIEW app_slice AS SELECT slice.*, thread.name AS thread FROM slice
    JOIN thread_track ON thread_track.id = track_id JOIN thread USING (utid) JOIN process USING (upid) WHERE process.name = 'APP';
CREATE PERFETTO VIEW picture AS SELECT ts, track.id AS surface FROM counter JOIN process_counter_track track ON track.id = track_id JOIN process USING (upid)
    WHERE value > 0 AND (track.name LIKE 'SurfaceView[%' OR track.name LIKE 'SurfaceTexture-%') AND process.name = 'APP';
CREATE PERFETTO VIEW intent AS SELECT MIN(ts) AS ts FROM slice WHERE name = 'MetricsLogger:launchObserverNotifyIntentStarted';
CREATE PERFETTO TABLE lift AS SELECT ts FROM (SELECT ts, LEAD(ts) OVER (ORDER BY ts) - ts AS pause FROM app_slice WHERE name GLOB 'deliverInputEvent src=0x1002*')
    WHERE pause IS NULL OR pause > 300e6;
"""

START = "SELECT (MIN(app_slice.ts + dur) - intent.ts) / 1e6 FROM intent JOIN app_slice ON app_slice.ts > intent.ts WHERE thread = 'RenderThread' AND name GLOB 'DrawFrame*'"
FROM_LINK = "SELECT (MIN(picture.ts) - intent.ts) / 1e6 FROM intent JOIN picture ON picture.ts > intent.ts"
FROM_TAP = "SELECT (MIN(picture.ts) - lift.ts) / 1e6 FROM (SELECT MAX(ts) AS ts FROM lift) lift JOIN picture ON picture.ts > lift.ts"
# The next video moves once 2 pictures follow each other. It has a surface of its own, or that of the one before with a new decoder.
TURNS = """WITH moving AS (SELECT * FROM (SELECT ts, surface, LEAD(ts) OVER (PARTITION BY surface ORDER BY ts) - ts AS pause FROM picture) WHERE pause < 100e6)
    SELECT (MIN(moving.ts) - lift.ts) / 1e6 FROM lift LEFT JOIN moving ON moving.ts > IIF(
        surface != (SELECT surface FROM moving WHERE ts < lift.ts ORDER BY ts DESC LIMIT 1),
        lift.ts,
        (SELECT MIN(ts) FROM slice WHERE name GLOB 'createCodec:*' AND ts > lift.ts))
    GROUP BY lift.ts ORDER BY lift.ts"""
# A write changes threads, and those can be too new for the trace to know their app.
WRITES = """SELECT ((SELECT MIN(ts + dur) FROM slice WHERE ts > clear.ts AND name GLOB 'execute COMMIT*') - ts) / 1e6
    FROM slice clear WHERE name = 'execute DELETE FROM queued' ORDER BY ts"""
# How late, and whether the app missed it. A frame that only waits behind another late one does not count.
FRAMES = """SELECT (actual.ts + actual.dur - expected.ts - expected.dur) / 1e6, actual.jank_type GLOB '*App Deadline Missed*' AND NOT actual.jank_type GLOB '*Buffer Stuffing*'
    FROM actual_frame_timeline_slice actual JOIN expected_frame_timeline_slice expected USING (upid, surface_frame_token) JOIN process USING (upid)
    WHERE process.name = 'APP' AND NOT actual.layer_name GLOB '*SurfaceView*' AND actual.dur > 0"""

TIMES = {"coldStart": START, "link": FROM_LINK, "list": FROM_TAP, "nextShort": TURNS, "quickShorts": TURNS, "queue": WRITES}
PLAYING = ["scrollUnderMini", "related", "openComments", "comments", "landscape", "shorts", "miniPlayer", "firstMiniPlayer"]
SCROLLS = ["scroll", "newVideos", "channels", "channelPage", "history", "home", *PLAYING]


def query(trace, sql, app):
    command = ["trace_processor_shell", "query", "--no-agent", "--format", "csv", trace]
    out = subprocess.run(command, input=(TABLES + sql).replace("APP", app), capture_output=True, text=True)
    if out.returncode:
        sys.exit(out.stderr)
    rows = list(csv.reader(out.stdout.strip().splitlines()))[1:]
    return [[None if value in ("[NULL]", "") else float(value) for value in row] for row in rows]


def report(test, traces, app):
    if test in PLAYING:
        for trace in traces:
            if query(trace, "SELECT COUNT(*) FROM picture", app) == [[0]]:
                print(f"{test}: no video played in {trace}, so its numbers do not count")
    if test in TIMES:
        rows = [[value for value, in query(trace, TIMES[test], app)] or [None] for trace in traces]
        times = sorted(value for row in rows for value in row if value is not None)
        missing = sum(value is None for row in rows for value in row)
        if times:
            print(f"{test}: median {statistics.median(times):.0f} ms ({times[0]:.0f} to {times[-1]:.0f}), {len(times)} values")
        print("   ", *(" ".join("-" if value is None else f"{value:.0f}" for value in row) for row in rows), sep="  ")
        if missing:
            print(f"    {missing} without a value")
    if test in SCROLLS or test == "queue":
        rounds = [query(trace, FRAMES, app) for trace in traces]
        late = sorted(overrun for frames in rounds for overrun, _ in frames)
        if not late:
            return print(f"{test}: no frames")
        p50, p90, p99 = (late[int((len(late) - 1) * share)] for share in (0.5, 0.9, 0.99))
        missed = ", ".join(f"{sum(missed for _, missed in frames):.0f}" for frames in rounds)
        print(f"{test}: missed by the app {missed} of {len(late)} frames in all, past the deadline P50 {p50:.1f} P90 {p90:.1f} P99 {p99:.1f} ms")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("tests", nargs="+", choices=[*TIMES, *SCROLLS], metavar="test", help=", ".join([*TIMES, *SCROLLS]))
    parser.add_argument("-s", dest="serial", required=True, help="of the phone, from `adb devices`")
    parser.add_argument("--app", default="io.github.redshark_dev.remora", help="Flow is io.github.aedev.flow")
    parser.add_argument("-n", dest="rounds", type=int, default=5)
    args = parser.parse_args()

    def adb(*command, **options):
        return subprocess.run(["adb", "-s", args.serial, *command], stdin=subprocess.DEVNULL, text=True, **options)

    def shell(command):
        return adb("shell", "-T", command, capture_output=True).stdout.strip()

    def check():
        heat = shell("dumpsys thermalservice | grep -m1 'Thermal Status'")
        if heat != "Thermal Status: 0":
            sys.exit(f"The phone is hot or gone, so the numbers would not count: {heat}")

    def boot():
        return shell("cat /proc/sys/kernel/random/boot_id")

    traces = HERE / "build/traces" / args.app
    traces.mkdir(parents=True, exist_ok=True)
    config = traces / "trace.cfg"
    config.write_text(CONFIG.replace("APP", args.app))
    shell(f"mkdir -p {PHONE}")
    adb("push", config, HERE / "phone.sh", PHONE, check=True, capture_output=True)
    shell(f"cmd package compile -f -m speed-profile {args.app}")

    for test in args.tests:
        check()
        before = boot()
        run = adb("shell", "-T", f"sh {PHONE}/phone.sh {args.app} {test} {args.rounds}", stdout=subprocess.PIPE)
        adb("wait-for-device")
        if boot() != before:
            sys.exit(f"The phone restarted during {test}. Check WiFi and mobile data, then run it again.")
        if run.stdout.strip() != "done":
            sys.exit(f"{test} did not finish: {run.stdout}")
        check()
        here = []
        for i in range(args.rounds + 1):
            there = f"/data/misc/perfetto-traces/remora-{test}-{i}.pftrace"
            if i:
                here.append(traces / f"{test}-{i}.pftrace")
                adb("pull", there, here[-1], check=True, capture_output=True)
            shell(f"rm -f {there}")
        report(test, here, args.app)


main()
