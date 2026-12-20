/**
 * Local database schema. Each entry upgrades the database by one version;
 * the current version is kept in PRAGMA user_version. Never edit a shipped
 * migration — append a new one.
 */
export const MIGRATIONS: string[] = [
  // v1 — media library
  `
  CREATE TABLE media (
    id            TEXT PRIMARY KEY,        -- MediaStore _ID
    uri           TEXT NOT NULL,
    name          TEXT,
    album_id      TEXT,
    album_name    TEXT,
    taken_at      INTEGER,                 -- ms since epoch
    modified_at   INTEGER,
    duration_ms   INTEGER,
    width         INTEGER,
    height        INTEGER,
    rotation      INTEGER,
    size_bytes    INTEGER,
    mime          TEXT,
    generation    INTEGER,
    lat           REAL,
    lng           REAL,
    location_checked INTEGER NOT NULL DEFAULT 0,
    excluded      INTEGER NOT NULL DEFAULT 0,  -- user chose to hide this video
    first_seen_at INTEGER NOT NULL,
    updated_at    INTEGER NOT NULL
  );
  CREATE INDEX media_taken_at ON media(taken_at);
  CREATE INDEX media_album ON media(album_id);

  CREATE TABLE albums (
    id       TEXT PRIMARY KEY,
    name     TEXT NOT NULL,
    count    INTEGER NOT NULL DEFAULT 0,
    selected INTEGER NOT NULL DEFAULT 1
  );

  CREATE TABLE scan_runs (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    started_at  INTEGER NOT NULL,
    finished_at INTEGER,
    mode        TEXT NOT NULL,
    scanned     INTEGER NOT NULL DEFAULT 0,
    inserted    INTEGER NOT NULL DEFAULT 0,
    updated     INTEGER NOT NULL DEFAULT 0,
    deleted     INTEGER NOT NULL DEFAULT 0,
    error       TEXT
  );

  CREATE TABLE settings (
    key   TEXT PRIMARY KEY,
    value TEXT
  );
  `,

  // v2 — video analysis and events
  `
  CREATE TABLE media_analysis (
    media_id    TEXT PRIMARY KEY REFERENCES media(id) ON DELETE CASCADE,
    version     INTEGER NOT NULL,          -- analyzer version; bump to re-analyze
    analyzed_at INTEGER NOT NULL,
    ms_taken    INTEGER,                   -- how long the analysis took
    samples     TEXT,                      -- JSON FrameSample[]
    quality     REAL,
    interest    REAL,
    best_ms     INTEGER,
    usable      REAL,
    faces_max   INTEGER,
    smile_max   REAL,
    error       TEXT
  );

  CREATE TABLE events (
    id             TEXT PRIMARY KEY,
    kind           TEXT NOT NULL,          -- trip | outing | day | moment
    start_at       INTEGER NOT NULL,
    end_at         INTEGER NOT NULL,
    days           INTEGER NOT NULL,
    video_count    INTEGER NOT NULL,
    total_ms       INTEGER NOT NULL,
    lat            REAL,
    lng            REAL,
    away_km        REAL,
    cover_media_id TEXT,
    score          REAL,
    reel_count     INTEGER NOT NULL DEFAULT 0, -- reels made from this event (stage 3+)
    hidden         INTEGER NOT NULL DEFAULT 0, -- user excluded this event
    updated_at     INTEGER NOT NULL
  );
  CREATE INDEX events_start ON events(start_at);

  CREATE TABLE event_media (
    event_id TEXT NOT NULL REFERENCES events(id) ON DELETE CASCADE,
    media_id TEXT NOT NULL,
    PRIMARY KEY (event_id, media_id)
  );
  CREATE INDEX event_media_media ON event_media(media_id);
  `,

  // v3 — reels
  `
  CREATE TABLE reels (
    id           TEXT PRIMARY KEY,
    event_id     TEXT,                    -- no FK: a reel outlives a regrouped event
    style        TEXT NOT NULL,
    title        TEXT NOT NULL,
    subtitle     TEXT,
    status       TEXT NOT NULL,           -- rendering | ready | failed
    error        TEXT,
    segments     TEXT NOT NULL,           -- JSON Segment[] (used to avoid repeats)
    cover_media_id TEXT,
    file_path    TEXT,
    duration_ms  INTEGER,
    size_bytes   INTEGER,
    gallery_uri  TEXT,                    -- set once saved to the gallery
    created_at   INTEGER NOT NULL,
    render_ms    INTEGER
  );
  CREATE INDEX reels_event ON reels(event_id);
  CREATE INDEX reels_created ON reels(created_at);
  `,
];

export const SCHEMA_VERSION = MIGRATIONS.length;
