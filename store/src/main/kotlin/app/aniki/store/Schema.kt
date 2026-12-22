package app.aniki.store

/**
 * The ledger's tables.
 *
 * Records are only ever added. An imported item that changed is added again under a new key; the older
 * version stays. Two triggers hold the app to this, so a mistake in the code can't rewrite the past.
 */
internal object Schema {
    const val VERSION = 1

    val tables = listOf(
        "CREATE TABLE meta(name TEXT PRIMARY KEY, value TEXT NOT NULL) WITHOUT ROWID",

        // Phones and watches come and go; each install gets its own row, and its records keep pointing at it.
        """CREATE TABLE device(
            id INTEGER PRIMARY KEY,
            uid TEXT NOT NULL UNIQUE,
            kind TEXT NOT NULL,
            label TEXT NOT NULL,
            first_seen INTEGER NOT NULL)""",

        // One row per unbroken run of the recorder. `alive` moves forward while it runs: time after it is unknown.
        """CREATE TABLE life(
            id INTEGER PRIMARY KEY,
            device INTEGER NOT NULL REFERENCES device(id),
            origin INTEGER,
            started INTEGER NOT NULL,
            alive INTEGER NOT NULL,
            app TEXT NOT NULL,
            reason TEXT NOT NULL,
            ended TEXT,
            UNIQUE(device, origin))""",

        """CREATE TABLE stream(
            id INTEGER PRIMARY KEY,
            name TEXT NOT NULL UNIQUE,
            kind TEXT NOT NULL,
            columns TEXT NOT NULL,
            about TEXT NOT NULL)""",

        // origin: the record's number on the device that made it, null when that is this one.
        // key: names an imported item, so that reading it twice stores it once.
        // enc: 0 JSON, 1 packed series, 2 compressed JSON. seen: when it was stored on the device that made it.
        """CREATE TABLE record(
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            device INTEGER NOT NULL REFERENCES device(id),
            origin INTEGER,
            stream INTEGER NOT NULL REFERENCES stream(id),
            t0 INTEGER NOT NULL,
            t1 INTEGER NOT NULL,
            zone INTEGER NOT NULL,
            n INTEGER NOT NULL,
            enc INTEGER NOT NULL,
            body BLOB NOT NULL,
            key TEXT,
            seen INTEGER NOT NULL,
            UNIQUE(device, origin),
            UNIQUE(stream, key))""",
        "CREATE INDEX record_by_time ON record(stream, t0)",

        // Counts per local day, kept as records come in, so the screens never have to scan the ledger.
        """CREATE TABLE tally(
            device INTEGER NOT NULL,
            stream INTEGER NOT NULL,
            day INTEGER NOT NULL,
            records INTEGER NOT NULL,
            samples INTEGER NOT NULL,
            bytes INTEGER NOT NULL,
            last INTEGER NOT NULL,
            PRIMARY KEY(device, stream, day)) WITHOUT ROWID""",

        // How far each import has read.
        "CREATE TABLE mark(name TEXT PRIMARY KEY, value TEXT NOT NULL) WITHOUT ROWID",

        """CREATE TRIGGER record_never_edited BEFORE UPDATE ON record
            BEGIN SELECT RAISE(ABORT, 'records are never edited'); END""",
    )

    /** Only the phone keeps everything; the watch lets go of what the phone has confirmed. */
    const val KEEP_ALL = """CREATE TRIGGER record_never_deleted BEFORE DELETE ON record
            BEGIN SELECT RAISE(ABORT, 'records are never deleted'); END"""
}
