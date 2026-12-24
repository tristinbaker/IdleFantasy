package com.fantasyidler.data.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/**
 * Builds a real version-9 database from the exported Room schema (schemas/.../9.json), fills
 * the player row, then opens it through Room with every migration. Room validates the
 * migrated tables against the version-10 entities, so a wrong column definition fails here.
 */
@RunWith(AndroidJUnit4::class)
@Config(manifest = Config.NONE, sdk = [34])
class FeatureStateMigrationTest {

    private val name = "migration_9_10.db"

    private fun schema9(): File =
        listOf(
            "schemas/com.fantasyidler.data.db.AppDatabase/9.json",
            "app/schemas/com.fantasyidler.data.db.AppDatabase/9.json",
        ).map(::File).first { it.exists() }

    private fun createVersion9(context: Context) {
        val file = context.getDatabasePath(name)
        file.parentFile?.mkdirs()
        file.delete()
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        val database = Json.parseToJsonElement(schema9().readText()).jsonObject.getValue("database").jsonObject
        for (entity in database.getValue("entities").jsonArray) {
            val e = entity.jsonObject
            val table = e.getValue("tableName").jsonPrimitive.content
            db.execSQL(e.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
            e["indices"]?.jsonArray?.forEach {
                db.execSQL(it.jsonObject.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
            }
        }
        database.getValue("setupQueries").jsonArray.forEach { db.execSQL(it.jsonPrimitive.content) }
        db.execSQL(
            "INSERT INTO players (id, skill_levels, skill_xp, inventory, equipped, flags, pets, coins) VALUES " +
                "(1, '{\"mining\":42}', '{\"mining\":123456}', '{\"iron_ore\":9}', '{\"head\":\"bronze_helm\"}', " +
                "'{\"current_hp\":66,\"ironman\":true}', '[{\"id\":\"rock_golem\"}]', 777777)",
        )
        db.version = 9
        db.close()
    }

    @Test
    fun `migration 9 to 10 keeps every player column and adds empty feature state`() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        createVersion9(context)

        val room = Room.databaseBuilder(context, AppDatabase::class.java, name)
            .addMigrations(
                MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6,
                MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10,
            )
            .allowMainThreadQueries()
            .build()
        try {
            val player = room.playerDao().getPlayer()!!
            assertEquals("{\"mining\":42}", player.skillLevels)
            assertEquals("{\"mining\":123456}", player.skillXp)
            assertEquals("{\"iron_ore\":9}", player.inventory)
            assertEquals("{\"head\":\"bronze_helm\"}", player.equipped)
            assertEquals("{\"current_hp\":66,\"ironman\":true}", player.flags)
            assertEquals("[{\"id\":\"rock_golem\"}]", player.pets)
            assertEquals(777_777L, player.coins)
            assertEquals("{}", player.featureState)
            assertEquals(1, room.playerDao().updateFeatureState("{\"hard_mode\":{}}"))
            assertEquals("{\"hard_mode\":{}}", room.playerDao().getPlayer()!!.featureState)
        } finally {
            room.close()
            context.deleteDatabase(name)
        }
    }
}
