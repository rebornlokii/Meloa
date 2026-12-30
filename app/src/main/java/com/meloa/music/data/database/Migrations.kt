package com.meloa.music.data.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Returns true if [table] already has a column named [column].
 *
 * Platform Auto Backup can restore a database that reports the right schema version but whose
 * columns have drifted, so migrations guard each `ALTER` with this check instead of assuming a
 * bare `ADD COLUMN` is safe (see the migration notes in CLAUDE.md / CONTRIBUTING).
 */
private fun SupportSQLiteDatabase.hasColumn(table: String, column: String): Boolean {
    query("PRAGMA table_info(`$table`)").use { cursor ->
        val nameIndex = cursor.getColumnIndex("name")
        if (nameIndex < 0) return false
        while (cursor.moveToNext()) {
            if (cursor.getString(nameIndex) == column) return true
        }
    }
    return false
}

private fun SupportSQLiteDatabase.addColumnIfMissing(table: String, column: String, ddl: String) {
    if (!hasColumn(table, column)) {
        execSQL("ALTER TABLE `$table` ADD COLUMN $ddl")
    }
}

/**
 * v1 -> v2: album-artist support for the unified library (issue #8).
 *
 * - `songs.album_artist_id`: id of the *effective* album artist (the song's `album_artist` when
 *   present, otherwise its primary track artist). Source-independent, so the "Group by Album
 *   Artist" Artists tab can collapse on it at runtime without forcing a re-sync.
 * - `navidrome_songs.album_artist` / `jellyfin_songs.album_artist`: carry the server's
 *   album-artist tag through the cloud cache so the unified projection can populate the above.
 *
 * Additive and idempotent — each column is added only when missing. `album_artist_id` is then
 * backfilled to the existing primary artist so the collapsed Artists tab is populated before the
 * next library sync recomputes precise values (e.g. collapsing compilations under one artist).
 */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.addColumnIfMissing("songs", "album_artist_id", "`album_artist_id` INTEGER NOT NULL DEFAULT 0")
        db.addColumnIfMissing("navidrome_songs", "album_artist", "`album_artist` TEXT")
        db.addColumnIfMissing("jellyfin_songs", "album_artist", "`album_artist` TEXT")

        db.execSQL("UPDATE songs SET album_artist_id = artist_id WHERE album_artist_id = 0")

        db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_album_artist_id` ON `songs` (`album_artist_id`)")
    }
}

/**
 * v2 -> v3: opt-in ListenBrainz scrobbling + MusicBrainz identifier storage.
 *
 * - `listenbrainz_pending_listens`: offline scrobble queue. Rows snapshot track metadata at
 *   enqueue time and are deleted on successful submission or permanent rejection.
 * - `songs.mb_recording_id` / `mb_release_id` / `mb_artist_id`: MusicBrainz identifiers, read
 *   from embedded file tags or applied via tag lookup. Scrobbles carry the recording MBID when
 *   known for better server-side matching.
 *
 * Additive and idempotent, per the Auto Backup drift guard above.
 */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
                CREATE TABLE IF NOT EXISTS `listenbrainz_pending_listens` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `listened_at_ms` INTEGER NOT NULL,
                    `track_name` TEXT NOT NULL,
                    `artist_name` TEXT NOT NULL,
                    `release_name` TEXT,
                    `duration_ms` INTEGER,
                    `recording_mbid` TEXT,
                    `source` TEXT NOT NULL,
                    `attempts` INTEGER NOT NULL DEFAULT 0,
                    `created_at_ms` INTEGER NOT NULL
                )
            """.trimIndent()
        )

        db.addColumnIfMissing("songs", "mb_recording_id", "`mb_recording_id` TEXT")
        db.addColumnIfMissing("songs", "mb_release_id", "`mb_release_id` TEXT")
        db.addColumnIfMissing("songs", "mb_artist_id", "`mb_artist_id` TEXT")
    }
}

/**
 * v3 -> v4: audio bookmarks — named position markers inside a track (audiobooks, DJ sets,
 * podcasts), grouped per song on the Bookmarks screen.
 *
 * `audio_bookmarks` snapshots song metadata at save time so a bookmark stays presentable even
 * if the underlying song leaves the library. Additive and idempotent, per the Auto Backup
 * drift guard above.
 */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
                CREATE TABLE IF NOT EXISTS `audio_bookmarks` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `song_id` TEXT NOT NULL,
                    `song_title` TEXT NOT NULL,
                    `artist_name` TEXT NOT NULL,
                    `album_art_uri` TEXT,
                    `title` TEXT NOT NULL,
                    `timestamp_ms` INTEGER NOT NULL,
                    `created_time` INTEGER NOT NULL
                )
            """.trimIndent()
        )
    }
}

/** v4 -> v5: app-private offline copies of Navidrome and Jellyfin tracks. */
val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
                CREATE TABLE IF NOT EXISTS `offline_tracks` (
                    `download_id` TEXT NOT NULL,
                    `attempt_id` TEXT NOT NULL,
                    `song_id` TEXT NOT NULL,
                    `source_uri` TEXT NOT NULL,
                    `provider` TEXT NOT NULL,
                    `title` TEXT NOT NULL,
                    `mime_type` TEXT,
                    `local_path` TEXT,
                    `state` TEXT NOT NULL,
                    `bytes_downloaded` INTEGER NOT NULL,
                    `total_bytes` INTEGER,
                    `created_at` INTEGER NOT NULL,
                    `updated_at` INTEGER NOT NULL,
                    `error_message` TEXT,
                    PRIMARY KEY(`download_id`)
                )
            """.trimIndent()
        )
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_offline_tracks_source_uri` " +
                "ON `offline_tracks` (`source_uri`)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_offline_tracks_song_id` " +
                "ON `offline_tracks` (`song_id`)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_offline_tracks_state` " +
                "ON `offline_tracks` (`state`)"
        )
    }
}

/**
 * v5 -> v6: playlist positions are unique, while song ids may repeat.
 *
 * M3U playlists can intentionally contain the same track more than once. The previous
 * `(playlist_id, song_id)` primary key silently collapsed those entries during persistence.
 * Existing rows are copied in their current order and assigned dense positions so even legacy
 * databases with duplicate sort values migrate without dropping a song.
 */
val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("DROP TABLE IF EXISTS `playlist_songs_v6`")
        db.execSQL(
            """
                CREATE TABLE `playlist_songs_v6` (
                    `playlist_id` TEXT NOT NULL,
                    `song_id` TEXT NOT NULL,
                    `sort_order` INTEGER NOT NULL,
                    PRIMARY KEY(`playlist_id`, `sort_order`)
                )
            """.trimIndent()
        )
        db.execSQL(
            """
                INSERT INTO `playlist_songs_v6` (`playlist_id`, `song_id`, `sort_order`)
                SELECT
                    `playlist_id`,
                    `song_id`,
                    ROW_NUMBER() OVER (
                        PARTITION BY `playlist_id`
                        ORDER BY `sort_order`, `rowid`
                    ) - 1
                FROM `playlist_songs`
            """.trimIndent()
        )
        db.execSQL("DROP TABLE `playlist_songs`")
        db.execSQL("ALTER TABLE `playlist_songs_v6` RENAME TO `playlist_songs`")
        db.execSQL(
            "CREATE INDEX `index_playlist_songs_playlist_id_sort_order` " +
                "ON `playlist_songs` (`playlist_id`, `sort_order`)"
        )
        db.execSQL(
            "CREATE INDEX `index_playlist_songs_song_id` ON `playlist_songs` (`song_id`)"
        )
    }
}

/**
 * Mix playlists: a pair rule can carry an authored DJ-style transition (start point, window and
 * volume keyframes) as JSON. Existing rules keep a NULL column and behave exactly as before.
 */
val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `transition_rules` ADD COLUMN `mixJson` TEXT")
    }
}

/**
 * v7 -> v8: Meloa upstream library/playback/cloud rewrite.
 *
 * Preserves all existing user data (songs, albums, artists, playlists, favourites, transition
 * mix JSON, history, downloads, bookmarks) while:
 * - rebuilding `songs` / `albums` / `artists` with NOCASE collation and the new composite indexes;
 * - recreating `song_artist_cross_ref` after the parent table rebuild;
 * - adding `playback_events` for the new listening-history store;
 * - indexing hot query paths on bookmarks, favourites, Jellyfin, ListenBrainz, offline downloads,
 *   search history and engagements;
 * - recreating the cached Navidrome tables with the multi-account primary key (the cache is
 *   repopulated by the next sync).
 */
val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("DROP TRIGGER IF EXISTS trg_favorites_insert_sync_song"); db.execSQL("DROP TRIGGER IF EXISTS trg_favorites_update_sync_song"); db.execSQL("DROP TRIGGER IF EXISTS trg_favorites_delete_sync_song") // Remove cross-table triggers before rebuilding songs.
        db.execSQL("CREATE TABLE `songs_backup_v8` AS SELECT * FROM `songs`")
        db.execSQL("CREATE TABLE `song_artist_cross_ref_backup_v8` AS SELECT * FROM `song_artist_cross_ref`")
        db.execSQL("DROP TABLE `song_artist_cross_ref`")
        db.execSQL("DROP TABLE `songs`")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `albums_new_v8` (" +
                "`id` INTEGER NOT NULL, `title` TEXT NOT NULL COLLATE NOCASE, " +
                "`artist_name` TEXT NOT NULL COLLATE NOCASE, `artist_id` INTEGER NOT NULL, " +
                "`album_art_uri_string` TEXT, `song_count` INTEGER NOT NULL, " +
                "`date_added` INTEGER NOT NULL, `year` INTEGER NOT NULL, " +
                "`album_artist` TEXT COLLATE NOCASE, PRIMARY KEY(`id`))"
        )
        db.execSQL(
            "INSERT INTO `albums_new_v8` (`id`, `title`, `artist_name`, `artist_id`, " +
                "`album_art_uri_string`, `song_count`, `date_added`, `year`, `album_artist`) " +
                "SELECT `id`, `title`, `artist_name`, `artist_id`, `album_art_uri_string`, " +
                "`song_count`, `date_added`, `year`, `album_artist` FROM `albums`"
        )
        db.execSQL("DROP TABLE `albums`")
        db.execSQL("ALTER TABLE `albums_new_v8` RENAME TO `albums`")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_albums_title_id` ON `albums` (`title`, `id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_albums_artist_id` ON `albums` (`artist_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_albums_artist_name_id` ON `albums` (`artist_name`, `id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_albums_album_artist_id` ON `albums` (`album_artist`, `id`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `artists_new_v8` (" +
                "`id` INTEGER NOT NULL, `name` TEXT NOT NULL COLLATE NOCASE, " +
                "`track_count` INTEGER NOT NULL, `image_url` TEXT, `custom_image_uri` TEXT, " +
                "PRIMARY KEY(`id`))"
        )
        db.execSQL(
            "INSERT INTO `artists_new_v8` (`id`, `name`, `track_count`, `image_url`, `custom_image_uri`) " +
                "SELECT `id`, `name`, `track_count`, `image_url`, `custom_image_uri` FROM `artists`"
        )
        db.execSQL("DROP TABLE `artists`")
        db.execSQL("ALTER TABLE `artists_new_v8` RENAME TO `artists`")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_artists_name_id` ON `artists` (`name`, `id`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `songs` (" +
                "`id` INTEGER NOT NULL, `title` TEXT NOT NULL COLLATE NOCASE, " +
                "`artist_name` TEXT NOT NULL COLLATE NOCASE, `artist_id` INTEGER NOT NULL, " +
                "`album_artist` TEXT, `album_artist_id` INTEGER NOT NULL DEFAULT 0, " +
                "`album_name` TEXT NOT NULL COLLATE NOCASE, `album_id` INTEGER NOT NULL, " +
                "`content_uri_string` TEXT NOT NULL, `album_art_uri_string` TEXT, " +
                "`duration` INTEGER NOT NULL, `genre` TEXT, `file_path` TEXT NOT NULL, " +
                "`parent_directory_path` TEXT NOT NULL, `is_favorite` INTEGER NOT NULL DEFAULT 0, " +
                "`lyrics` TEXT DEFAULT null, `track_number` INTEGER NOT NULL DEFAULT 0, " +
                "`disc_number` INTEGER DEFAULT null, `year` INTEGER NOT NULL DEFAULT 0, " +
                "`date_added` INTEGER NOT NULL DEFAULT 0, `mime_type` TEXT, `bitrate` INTEGER, " +
                "`sample_rate` INTEGER, `artists_json` TEXT, `source_type` INTEGER NOT NULL DEFAULT 0, " +
                "`media_store_date_added` INTEGER NOT NULL DEFAULT 0, " +
                "`media_store_date_modified` INTEGER NOT NULL DEFAULT 0, " +
                "`title_user_edited` INTEGER NOT NULL DEFAULT 0, " +
                "`artist_user_edited` INTEGER NOT NULL DEFAULT 0, " +
                "`album_user_edited` INTEGER NOT NULL DEFAULT 0, " +
                "`genre_user_edited` INTEGER NOT NULL DEFAULT 0, `mb_recording_id` TEXT, " +
                "`mb_release_id` TEXT, `mb_artist_id` TEXT, PRIMARY KEY(`id`), " +
                "FOREIGN KEY(`album_id`) REFERENCES `albums`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
                "FOREIGN KEY(`artist_id`) REFERENCES `artists`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )"
        )
        db.execSQL(
            "INSERT INTO `songs` (`id`, `title`, `artist_name`, `artist_id`, `album_artist`, " +
                "`album_artist_id`, `album_name`, `album_id`, `content_uri_string`, " +
                "`album_art_uri_string`, `duration`, `genre`, `file_path`, `parent_directory_path`, " +
                "`is_favorite`, `lyrics`, `track_number`, `disc_number`, `year`, `date_added`, " +
                "`mime_type`, `bitrate`, `sample_rate`, `artists_json`, `source_type`, " +
                "`media_store_date_added`, `media_store_date_modified`, `title_user_edited`, " +
                "`artist_user_edited`, `album_user_edited`, `genre_user_edited`, `mb_recording_id`, " +
                "`mb_release_id`, `mb_artist_id`) SELECT `id`, `title`, `artist_name`, `artist_id`, " +
                "`album_artist`, `album_artist_id`, `album_name`, `album_id`, `content_uri_string`, " +
                "`album_art_uri_string`, `duration`, `genre`, `file_path`, `parent_directory_path`, " +
                "`is_favorite`, `lyrics`, `track_number`, `disc_number`, `year`, `date_added`, " +
                "`mime_type`, `bitrate`, `sample_rate`, `artists_json`, `source_type`, " +
                "`media_store_date_added`, `media_store_date_modified`, `title_user_edited`, " +
                "`artist_user_edited`, `album_user_edited`, `genre_user_edited`, `mb_recording_id`, " +
                "`mb_release_id`, `mb_artist_id` FROM `songs_backup_v8`"
        )
        db.execSQL("DROP TABLE `songs_backup_v8`")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `song_artist_cross_ref` (" +
                "`song_id` INTEGER NOT NULL, `artist_id` INTEGER NOT NULL, " +
                "`is_primary` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`song_id`, `artist_id`), " +
                "FOREIGN KEY(`song_id`) REFERENCES `songs`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
                "FOREIGN KEY(`artist_id`) REFERENCES `artists`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        db.execSQL(
            "INSERT INTO `song_artist_cross_ref` (`song_id`, `artist_id`, `is_primary`) " +
                "SELECT `song_id`, `artist_id`, `is_primary` FROM `song_artist_cross_ref_backup_v8`"
        )
        db.execSQL("DROP TABLE `song_artist_cross_ref_backup_v8`")
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_song_artist_cross_ref_artist_id_song_id` " +
                "ON `song_artist_cross_ref` (`artist_id`, `song_id`)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_song_artist_cross_ref_is_primary` " +
                "ON `song_artist_cross_ref` (`is_primary`)"
        )

        db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_title_id` ON `songs` (`title`, `id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_album_id_source_type_parent_directory_path` ON `songs` (`album_id`, `source_type`, `parent_directory_path`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_artist_id_parent_directory_path` ON `songs` (`artist_id`, `parent_directory_path`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_artist_name_title_id` ON `songs` (`artist_name`, `title`, `id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_album_name_disc_number_track_number_id` ON `songs` (`album_name`, `disc_number`, `track_number`, `id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_genre_parent_directory_path` ON `songs` (`genre`, `parent_directory_path`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_file_path` ON `songs` (`file_path`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_content_uri_string` ON `songs` (`content_uri_string`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_album_art_uri_string` ON `songs` (`album_art_uri_string`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_date_added_id` ON `songs` (`date_added`, `id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_duration_id` ON `songs` (`duration`, `id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_source_type_album_id` ON `songs` (`source_type`, `album_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_source_type_content_uri_string` ON `songs` (`source_type`, `content_uri_string`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_album_artist_id_source_type_parent_directory_path` ON `songs` (`album_artist_id`, `source_type`, `parent_directory_path`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_parent_directory_path_source_type_album_id` ON `songs` (`parent_directory_path`, `source_type`, `album_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_parent_directory_path_title_source_type_album_art_uri_string` ON `songs` (`parent_directory_path`, `title`, `source_type`, `album_art_uri_string`)")

        // Listening history table added upstream.
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `playback_events` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `song_id` TEXT NOT NULL, " +
                "`timestamp` INTEGER NOT NULL, `duration_ms` INTEGER NOT NULL, " +
                "`start_timestamp` INTEGER NOT NULL, `end_timestamp` INTEGER NOT NULL)"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_playback_events_end_timestamp` ON `playback_events` (`end_timestamp`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_playback_events_timestamp` ON `playback_events` (`timestamp`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_playback_events_song_id_end_timestamp` ON `playback_events` (`song_id`, `end_timestamp`)")

        // Index-only updates on tables whose shape did not change.
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_audio_bookmarks_created_time` ON `audio_bookmarks` (`created_time`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_audio_bookmarks_song_id_created_time` ON `audio_bookmarks` (`song_id`, `created_time`)")

        db.execSQL("DROP INDEX IF EXISTS `index_favorites_timestamp`")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_favorites_isFavorite_songId` ON `favorites` (`isFavorite`, `songId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_favorites_isFavorite_timestamp_songId` ON `favorites` (`isFavorite`, `timestamp`, `songId`)")

        db.execSQL("DROP INDEX IF EXISTS `index_jellyfin_songs_playlist_id`")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_jellyfin_songs_date_added` ON `jellyfin_songs` (`date_added`)")

        db.execSQL("CREATE INDEX IF NOT EXISTS `index_listenbrainz_pending_listens_listened_at_ms` ON `listenbrainz_pending_listens` (`listened_at_ms`)")

        db.execSQL("DROP INDEX IF EXISTS `index_offline_tracks_state`")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_offline_tracks_state_created_at` ON `offline_tracks` (`state`, `created_at`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_offline_tracks_state_updated_at` ON `offline_tracks` (`state`, `updated_at`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_offline_tracks_updated_at` ON `offline_tracks` (`updated_at`)")

        db.execSQL("DROP INDEX IF EXISTS `index_playlist_songs_playlist_id_sort_order`")

        db.execSQL("CREATE INDEX IF NOT EXISTS `index_search_history_query` ON `search_history` (`query`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_search_history_timestamp` ON `search_history` (`timestamp`)")

        db.execSQL("CREATE INDEX IF NOT EXISTS `index_song_engagements_last_played_timestamp` ON `song_engagements` (`last_played_timestamp`)")

        // Navidrome cache now keys rows by account. It is a rebuildable server cache.
        db.execSQL("DROP TABLE IF EXISTS `navidrome_songs`")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `navidrome_songs` (" +
                "`account_id` TEXT NOT NULL, `id` TEXT NOT NULL, `navidrome_id` TEXT NOT NULL, " +
                "`playlist_id` TEXT NOT NULL, `title` TEXT NOT NULL, `artist` TEXT NOT NULL, " +
                "`artist_id` TEXT, `album_artist` TEXT, `album` TEXT NOT NULL, `album_id` TEXT, " +
                "`cover_art_id` TEXT, `duration` INTEGER NOT NULL, `track_number` INTEGER NOT NULL, " +
                "`disc_number` INTEGER NOT NULL, `year` INTEGER NOT NULL, `genre` TEXT, " +
                "`bitRate` INTEGER, `mime_type` TEXT, `suffix` TEXT, `path` TEXT NOT NULL, " +
                "`date_added` INTEGER NOT NULL, PRIMARY KEY(`account_id`, `id`))"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_navidrome_songs_account_id_navidrome_id` ON `navidrome_songs` (`account_id`, `navidrome_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_navidrome_songs_account_id_playlist_id_date_added` ON `navidrome_songs` (`account_id`, `playlist_id`, `date_added`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_navidrome_songs_date_added` ON `navidrome_songs` (`date_added`)")
        db.execSQL("DROP TABLE IF EXISTS `navidrome_playlists`")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `navidrome_playlists` (" +
                "`account_id` TEXT NOT NULL, `id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                "`comment` TEXT, `owner` TEXT, `cover_art_id` TEXT, `song_count` INTEGER NOT NULL, " +
                "`duration` INTEGER NOT NULL, `public` INTEGER NOT NULL, " +
                "`last_sync_time` INTEGER NOT NULL, PRIMARY KEY(`account_id`, `id`))"
        )

        // Reinstall runtime triggers after the songs table rebuild.
        MeloaMusicDatabase.installFavoriteSyncTriggers(db)
        MeloaMusicDatabase.installSongsSearchSyncTriggers(db)
    }
}
