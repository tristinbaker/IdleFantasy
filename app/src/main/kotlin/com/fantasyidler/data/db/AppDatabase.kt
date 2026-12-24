package com.fantasyidler.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.fantasyidler.data.db.dao.*
import com.fantasyidler.data.model.*

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE skill_sessions ADD COLUMN is_worker_session INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE skill_sessions ADD COLUMN efficiency_multiplier REAL NOT NULL DEFAULT 1.0")
    }
}

val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE skill_sessions ADD COLUMN worker_slot INTEGER NOT NULL DEFAULT 0")
        db.execSQL("UPDATE skill_sessions SET worker_slot = 1 WHERE is_worker_session = 1")
    }
}

val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE skill_sessions ADD COLUMN catalyst_key TEXT")
        db.execSQL("ALTER TABLE skill_sessions ADD COLUMN catalyst_qty INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE skill_sessions ADD COLUMN level_at_start INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `themes` (" +
                "`name` TEXT NOT NULL, " +
                "`display_name` TEXT NOT NULL, " +
                "`base` TEXT NOT NULL, " +
                "`colours` TEXT NOT NULL, " +
                "`scheme` TEXT NOT NULL, " +
                "PRIMARY KEY(`name`))"
        )
    }
}

val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE skill_sessions ADD COLUMN start_elapsed_ms INTEGER")
        db.execSQL("ALTER TABLE skill_sessions ADD COLUMN start_boot_count INTEGER")
    }
}

val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE skill_sessions ADD COLUMN is_elder_session INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_8_9 = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE skill_sessions ADD COLUMN consumed_materials TEXT")
    }
}

/** Per-feature player state ([FeatureState]), so new features stop growing PlayerFlags. */
val MIGRATION_9_10 = object : Migration(9, 10) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE players ADD COLUMN feature_state TEXT NOT NULL DEFAULT '{}'")
    }
}

@Database(
    entities = [
        Player::class,
        SkillSession::class,
        QuestProgress::class,
        FarmingPatch::class,
        GlobalState::class,
        ArenaRecord::class,
        CustomTheme::class,
    ],
    version = 10,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun playerDao(): PlayerDao
    abstract fun skillSessionDao(): SkillSessionDao
    abstract fun questProgressDao(): QuestProgressDao
    abstract fun farmingPatchDao(): FarmingPatchDao
    abstract fun globalStateDao(): GlobalStateDao
    abstract fun arenaRecordDao(): ArenaRecordDao
    abstract fun customThemeDao(): CustomThemeDao
}
