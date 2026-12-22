package app.aniki.store

/**
 * The ledger's tables.
 *
 * Records are only ever added. An imported item that changed is added again under a new key; the older
 * version stays. The log of reads is only added to as well: the row of a look, or of an hour, counts up while it
 * goes on, and never down. Triggers hold the app to this, so a mistake in the code can't rewrite the past.
 */
internal object Schema {
    const val VERSION = 1

    val tables = listOf(
        "CREATE TABLE meta(name TEXT PRIMARY KEY, value TEXT NOT NULL) WITHOUT ROWID",

        // Phones come and go, and a watch may join them. Each install gets its own row, and its records keep pointing at it.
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

        // The log of reads. One row for each look at something, or for an hour of what arrived by itself through one door.
        // rights: what it was allowed by. about: which part, such as a kind of health record. seen and kept: how much of
        // it was looked at and stored. first and last: the records it brought lie between these.
        """CREATE TABLE read(
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            device INTEGER NOT NULL REFERENCES device(id),
            source TEXT NOT NULL,
            door TEXT NOT NULL,
            rights TEXT,
            about TEXT,
            t0 INTEGER NOT NULL,
            t1 INTEGER NOT NULL,
            seen INTEGER NOT NULL,
            kept INTEGER NOT NULL,
            first INTEGER,
            last INTEGER,
            trouble TEXT)""",
        "CREATE INDEX read_by_source ON read(source, id)",

        // origin: the record's number on the device that made it, null when that is this one. Only a watch will need it.
        // key: names an imported item, so that reading it twice stores it once.
        // enc: 0 JSON, 1 packed series, 2 compressed JSON. seen: when it was stored on the device that made it.
        // read: the look that brought it. The recorder's words about itself have none.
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
            read INTEGER REFERENCES read(id),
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
        """CREATE TRIGGER record_never_deleted BEFORE DELETE ON record
            BEGIN SELECT RAISE(ABORT, 'records are never deleted'); END""",
        """CREATE TRIGGER read_only_counts_up BEFORE UPDATE ON read
            WHEN NEW.id IS NOT OLD.id OR NEW.device IS NOT OLD.device OR NEW.source IS NOT OLD.source OR NEW.door IS NOT OLD.door
                OR NEW.rights IS NOT OLD.rights OR NEW.about IS NOT OLD.about OR NEW.t0 IS NOT OLD.t0 OR NEW.t1 < OLD.t1
                OR NEW.seen < OLD.seen OR NEW.kept < OLD.kept OR (OLD.first IS NOT NULL AND NEW.first IS NOT OLD.first)
                OR (OLD.last IS NOT NULL AND (NEW.last IS NULL OR NEW.last < OLD.last)) OR (OLD.trouble IS NOT NULL AND NEW.trouble IS NOT OLD.trouble)
            BEGIN SELECT RAISE(ABORT, 'the log of reads only counts up'); END""",
        """CREATE TRIGGER read_never_deleted BEFORE DELETE ON read
            BEGIN SELECT RAISE(ABORT, 'reads are never deleted'); END""",
    )
}
