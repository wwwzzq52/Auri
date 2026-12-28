package com.example.calmbuds.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class HeadsetStatsDatabase(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    DB_NAME,
    null,
    DB_VERSION
) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $TABLE_DEVICES (
                $COL_DEV_ID TEXT PRIMARY KEY,
                $COL_DEV_NAME TEXT NOT NULL,
                $COL_DEV_CUSTOM_NAME TEXT,
                $COL_DEV_ICON TEXT NOT NULL,
                $COL_DEV_MERGED_INTO TEXT,
                $COL_DEV_SORT_ORDER INTEGER NOT NULL DEFAULT 0,
                $COL_DEV_LAST_SEEN INTEGER NOT NULL DEFAULT 0,
                $COL_DEV_IS_DEMO INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE $TABLE_SESSIONS (
                $COL_SES_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $COL_SES_DEVICE_ID TEXT NOT NULL,
                $COL_SES_START INTEGER NOT NULL,
                $COL_SES_END INTEGER NOT NULL,
                $COL_SES_DURATION INTEGER NOT NULL,
                $COL_SES_AVG_DB REAL NOT NULL,
                $COL_SES_SAMPLES INTEGER NOT NULL DEFAULT 1,
                $COL_SES_ACTIVE INTEGER NOT NULL DEFAULT 0,
                $COL_SES_IS_DEMO INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_sessions_start ON $TABLE_SESSIONS($COL_SES_START)")
        db.execSQL("CREATE INDEX idx_sessions_device ON $TABLE_SESSIONS($COL_SES_DEVICE_ID)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Future migrations go here.
    }

    companion object {
        const val DB_NAME = "calmbuds_stats.db"
        const val DB_VERSION = 1

        const val TABLE_DEVICES = "headset_devices"
        const val COL_DEV_ID = "id"
        const val COL_DEV_NAME = "name"
        const val COL_DEV_CUSTOM_NAME = "custom_name"
        const val COL_DEV_ICON = "icon_type"
        const val COL_DEV_MERGED_INTO = "merged_into_id"
        const val COL_DEV_SORT_ORDER = "sort_order"
        const val COL_DEV_LAST_SEEN = "last_seen_ms"
        const val COL_DEV_IS_DEMO = "is_demo"

        const val TABLE_SESSIONS = "listening_sessions"
        const val COL_SES_ID = "id"
        const val COL_SES_DEVICE_ID = "device_id"
        const val COL_SES_START = "start_ms"
        const val COL_SES_END = "end_ms"
        const val COL_SES_DURATION = "duration_sec"
        const val COL_SES_AVG_DB = "avg_volume_db"
        const val COL_SES_SAMPLES = "sample_count"
        const val COL_SES_ACTIVE = "is_active"
        const val COL_SES_IS_DEMO = "is_demo"
    }
}
