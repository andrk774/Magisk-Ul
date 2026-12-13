"""Verify the actual SQL of the v1 to v2 migration on an in-memory SQLite database."""
from pathlib import Path
import re
import sqlite3

source = Path(__file__).resolve().parents[1] / "app/core/src/main/java/com/topjohnwu/magisk/core"
sql = re.findall(r'execSQL\("([^"]+)"\)', (source / "data/SuLogDao.kt").read_text())
assert len(sql) == 3
assert "fallbackToDestructiveMigration" not in (source / "di/ServiceLocator.kt").read_text()

def database():
    db = sqlite3.connect(":memory:")
    db.execute("""CREATE TABLE logs (
        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, fromUid INTEGER NOT NULL,
        toUid INTEGER NOT NULL, fromPid INTEGER NOT NULL, packageName TEXT NOT NULL,
        appName TEXT NOT NULL, command TEXT NOT NULL, action INTEGER NOT NULL, time INTEGER NOT NULL)""")
    with db:
        db.executemany("INSERT INTO logs VALUES(?,?,?,?,?,?,?,?,?)",
                       ((i, 12, 13, 14, "sample", "Пример", "event"+str(i), 1, i*1000)
                        for i in range(1, 10001)))
    return db

for fail in (False, True):
    db = database()
    before = db.execute("SELECT * FROM logs ORDER BY id").fetchall()
    db.execute("BEGIN")
    try:
        for statement in sql:
            db.execute(statement)
        if fail:
            db.execute(sql[0])
        db.commit()
    except sqlite3.OperationalError:
        if not fail:
            raise
        db.rollback()
    after = db.execute("SELECT * FROM logs ORDER BY id").fetchall()
    assert after == (before if fail else [row + (-1, "", "") for row in before])
    db.close()
print("PASS SQLite 10000 synthetic rows, v1->v2 migration, rollback on duplicate column")
