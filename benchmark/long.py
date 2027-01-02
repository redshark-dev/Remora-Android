#!/usr/bin/env python3
"""Writes long.db, a Remora backup with a list of 2,000 videos and swipes other than the usual ones.

Only the first video exists. Import it under Settings, Backup, and play the list "Long" to get a queue as long.
"""

import json
import sqlite3
from pathlib import Path

HERE = Path(__file__).parent
newest = max((HERE.parent / "app/schemas/io.github.redshark_dev.remora.Storage").glob("*.json"), key=lambda file: int(file.stem))
schema = json.loads(newest.read_text())["database"]
file = HERE / "build/long.db"
file.parent.mkdir(exist_ok=True)
file.unlink(missing_ok=True)
with sqlite3.connect(file) as db:
    for entity in schema["entities"]:
        for sql in [entity["createSql"], *(index["createSql"] for index in entity.get("indices", []))]:
            db.execute(sql.replace("${TABLE_NAME}", entity["tableName"]))
    for sql in schema["setupQueries"]:
        db.execute(sql)
    db.execute(f"PRAGMA user_version = {schema['version']}")
    db.execute("INSERT INTO own_list (id, name, used, `order`, gone) VALUES ('long', 'Long', 1, 'Mine', 0)")
    db.executemany(
        "INSERT INTO kept (video, list, title, channel, seconds, since, position, short) VALUES (?, 'long', ?, 'Benchmark', 634, 1, ?, 0)",
        ((f"{i:011}" if i else "aqz-KE-bpKQ", f"Long list, video number {i + 1} of 2,000", i) for i in range(2000)),
    )
    db.executemany("INSERT INTO setting VALUES (?, ?)", {"ForgetWaiting": "Never", "ForgetPlayed": "Never", "Swiping": "Next,Watched,Share,Channel"}.items())
print(file)
