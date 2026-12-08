"""Create a new, fictional Room database for the disposable Android upgrade emulator."""
import argparse
import json
import sqlite3
from pathlib import Path


def seed(schema_path: Path, output: Path) -> None:
    schema = json.loads(schema_path.read_text())["database"]
    with output.open("xb"):
        pass
    with sqlite3.connect(output) as database:
        database.execute(f"PRAGMA user_version={int(schema['version'])}")
        for entity in schema["entities"]:
            table = entity["tableName"]
            database.execute(entity["createSql"].replace("${TABLE_NAME}", table))
            for index in entity.get("indices", []):
                database.execute(index["createSql"].replace("${TABLE_NAME}", table))
        for query in schema["setupQueries"]:
            database.execute(query)
        day = {
            "date": "2026-12-03",
            "id": "upgrade-fixture",
            "inAt": 1796265900000,
            "outAt": 1796297400000,
            "status": "FULL_DAY",
            "late": 0,
            "allowance": 0,
            "otMinutes": 0,
            "permissionMinutes": 0,
            "workedMinutes": 525,
            "extraWork": "",
            "coffHalfDays": 0,
            "zone": "Asia/Kolkata",
            "secondShift": 0,
            "rules": "{}",
            "isHoliday": 0,
        }
        columns = ", ".join(day)
        parameters = ", ".join("?" for _ in day)
        database.execute(f"INSERT INTO days ({columns}) VALUES ({parameters})", tuple(day.values()))
        database.execute("INSERT INTO settings VALUES ('timezone', 'Asia/Kolkata')")
        database.execute("INSERT INTO meta VALUES ('owner', 'b86a8e78-fc55-49d2-b309-27bd570c940f')")
        database.execute(
            "INSERT INTO outbox (id, kind, key, stream, payload, baseRevision) VALUES (?, ?, ?, ?, ?, ?)",
            ("upgrade-pending", "day", day["date"], "day/" + day["date"], json.dumps(day), 0),
        )


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("schema", type=Path)
    parser.add_argument("output", type=Path)
    arguments = parser.parse_args()
    seed(arguments.schema, arguments.output)
