package com.kavvisha.smsexpensetracker.core.db

/**
 * Schema from the spec, plus columns the validation view needs (marked +).
 * Identical to the Expo app's V1. Migrations use PRAGMA user_version: add a
 * new list to MIGRATIONS and never edit V1.
 */
private val V1 = listOf(
    """
    CREATE TABLE IF NOT EXISTS import_log (
      id INTEGER PRIMARY KEY,
      started_at INTEGER NOT NULL,
      finished_at INTEGER,
      source TEXT NOT NULL,          -- 'file' | 'folder' | 'full'
      file_name TEXT,
      scanned INTEGER NOT NULL DEFAULT 0,
      bank_sms INTEGER NOT NULL DEFAULT 0,
      new_sms INTEGER NOT NULL DEFAULT 0,
      skipped_old INTEGER NOT NULL DEFAULT 0,
      error TEXT
    )
    """,
    """
    CREATE TABLE IF NOT EXISTS sms (
      id TEXT PRIMARY KEY,            -- hash(address+date+body); the PK is the UNIQUE index
      address TEXT NOT NULL,
      date_ms INTEGER NOT NULL,
      body TEXT NOT NULL,
      import_id INTEGER
    )
    """,
    "CREATE INDEX IF NOT EXISTS sms_date ON sms(date_ms)",
    """
    CREATE TABLE IF NOT EXISTS txn (
      id INTEGER PRIMARY KEY,
      sms_id TEXT NOT NULL UNIQUE REFERENCES sms(id),
      rule_id TEXT,                   -- NULL = unrecognised
      bank TEXT,                      -- +
      account_key TEXT,               -- + e.g. 'ntb:card:4862'
      account TEXT,                   -- e.g. 'Amex 4862'
      date_ms INTEGER NOT NULL,
      month TEXT NOT NULL,            -- 'YYYY-MM' (Asia/Colombo)
      merchant TEXT,
      merchant_key TEXT,              -- + normalised merchant for merchant_category
      currency TEXT,
      amount_orig REAL,
      amount_lkr REAL,                -- signed: refunds negative
      fx_method TEXT,                 -- 'none' | 'balance_delta' | 'estimated'
      fx_rate REAL,                   -- +
      balance_after REAL,
      direction TEXT,                 -- + 'in' | 'out'
      status TEXT NOT NULL,           -- 'counted' | 'excluded' | 'refund' | 'unrecognised'
      reason TEXT,
      category TEXT,
      category_source TEXT,           -- + 'user' | 'rule' | 'original' | 'keyword' | 'foreign' | 'fallback'
      match_spans TEXT,               -- JSON offsets for highlighting
      linked_sms_id TEXT              -- + refund → purchase, duplicate → original
    )
    """,
    "CREATE INDEX IF NOT EXISTS txn_month ON txn(month, date_ms)",
    "CREATE INDEX IF NOT EXISTS txn_merchant ON txn(merchant_key)",
    "CREATE TABLE IF NOT EXISTS merchant_category (merchant TEXT PRIMARY KEY, category TEXT NOT NULL)",
    """
    CREATE TABLE IF NOT EXISTS month_state (
      month TEXT PRIMARY KEY,
      verified_at INTEGER,
      fingerprint TEXT                -- + detects import changes that clear verified_at
    )
    """,
    """
    CREATE TABLE IF NOT EXISTS balance_gap (
      id INTEGER PRIMARY KEY,
      account TEXT,
      month TEXT,
      from_txn INTEGER,
      to_txn INTEGER,
      gap_lkr REAL,
      account_key TEXT,               -- +
      from_date_ms INTEGER,           -- +
      to_date_ms INTEGER,             -- +
      expected_lkr REAL,              -- +
      actual_lkr REAL                 -- +
    )
    """,
    "CREATE INDEX IF NOT EXISTS balance_gap_month ON balance_gap(month)",
    "CREATE TABLE IF NOT EXISTS import_state (key TEXT PRIMARY KEY, value TEXT)",
)

/** Kotlin version: the user's sender choices (turned-off built-in senders, added senders). */
private val V2 = listOf(
    """
    CREATE TABLE IF NOT EXISTS sender_choice (
      address TEXT PRIMARY KEY,       -- normalised: lower-case, no spaces
      display TEXT NOT NULL,          -- as the SMS app shows it
      bank TEXT,                      -- bank id from the rules
      enabled INTEGER NOT NULL DEFAULT 1
    )
    """,
)

/** Kotlin version: categories the user adds (assigned to vendors by hand; they have no keywords). */
private val V3 = listOf(
    """
    CREATE TABLE IF NOT EXISTS user_category (
      id TEXT PRIMARY KEY,            -- 'u_…', never clashes with rules.json ids
      name TEXT NOT NULL,
      grp TEXT NOT NULL,              -- everyday | cash | loan | transfer | not_spending
      created_at INTEGER NOT NULL
    )
    """,
)

private val MIGRATIONS: List<List<String>> = listOf(V1, V2, V3)

fun migrate(db: SqlDb) {
    val current = db.first("PRAGMA user_version")?.long("user_version")?.toInt() ?: 0
    for (v in current until MIGRATIONS.size) {
        db.transaction {
            for (statement in MIGRATIONS[v]) db.exec(statement.trimIndent())
            db.exec("PRAGMA user_version = ${v + 1}")
        }
    }
}
