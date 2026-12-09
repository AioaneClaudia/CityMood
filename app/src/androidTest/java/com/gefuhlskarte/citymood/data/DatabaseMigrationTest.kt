package com.gefuhlskarte.citymood.data

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Verifică faptul că utilizatorii care aveau aplicația cu baza de date la versiunea 4
 * nu își pierd stările și jurnalul după actualizare (versiunea 5: metadate de context;
 * versiunea 6: emoția detectată de cameră).
 *
 * Rulează pe telefon sau emulator: click dreapta pe fișier → Run 'DatabaseMigrationTest'.
 */
@RunWith(AndroidJUnit4::class)
class DatabaseMigrationTest {

    private val dbName = "citymood-migration-test.db"
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(dbName)
    }

    @After
    fun tearDown() {
        context.deleteDatabase(dbName)
    }

    /** Creează o bază de date exact ca în versiunea 4 a aplicației și pune în ea date vechi. */
    private fun createVersion4Database() {
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(4) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    // Tabelul de stări, așa cum era înainte de metadate
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS mood_entries (
                            id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                            placeName TEXT NOT NULL,
                            moodLabel TEXT NOT NULL,
                            emoji TEXT NOT NULL,
                            valence REAL NOT NULL,
                            arousal REAL NOT NULL,
                            createdAt INTEGER NOT NULL
                        )
                        """.trimIndent()
                    )

                    // Tabelul jurnalului, construit cu migrările reale 1 → 4 ale aplicației
                    CityMoodDatabase.MIGRATION_1_2.migrate(db)
                    CityMoodDatabase.MIGRATION_2_3.migrate(db)
                    CityMoodDatabase.MIGRATION_3_4.migrate(db)
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()

        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        helper.writableDatabase.apply {
            execSQL(
                """
                INSERT INTO mood_entries (placeName, moodLabel, emoji, valence, arousal, createdAt)
                VALUES ('Olivo', 'Happy', '😊', 0.6, 0.4, 1000)
                """.trimIndent()
            )
            execSQL(
                """
                INSERT INTO travel_journal (placeName, description, createdAt)
                VALUES ('Cluj-Napoca', 'Prima zi în oraș', 2000)
                """.trimIndent()
            )
        }
        helper.close()
    }

    private fun openWithRoom(): CityMoodDatabase =
        Room.databaseBuilder(context, CityMoodDatabase::class.java, dbName)
            .addMigrations(*CityMoodDatabase.ALL_MIGRATIONS)
            .build()

    @Test
    fun oldMoodsSurviveMigrationAndHaveEmptyContext() {
        createVersion4Database()

        // Room rulează migrarea 4 → 5 și verifică schema. Dacă schema nu se potrivește
        // cu clasa MoodEntry, testul pică aici.
        val database = openWithRoom()
        val moods = runBlocking { database.moodDao().getAllMoods().first() }
        database.close()

        assertEquals(1, moods.size)
        val old = moods.single()

        assertEquals("Olivo", old.placeName)
        assertEquals("Happy", old.moodLabel)
        assertEquals(0.6f, old.valence, 0.0001f)
        assertEquals(0.4f, old.arousal, 0.0001f)
        assertEquals(1000L, old.createdAt)

        // Metadatele noi lipsesc (null), nu sunt 0
        assertNull(old.latitude)
        assertNull(old.temperature)
        assertNull(old.weatherDescription)
        assertNull(old.season)
        assertNull(old.socialContext)
        assertNull(old.detectedEmotion)
        assertNull(old.probHappy)
        assertNull(old.detectionModel)
    }

    @Test
    fun travelJournalSurvivesMigration() {
        createVersion4Database()

        val database = openWithRoom()
        val entries = runBlocking { database.travelJournalDao().getAllEntries().first() }
        database.close()

        assertEquals(1, entries.size)
        assertEquals("Cluj-Napoca", entries.single().placeName)
        assertEquals("Prima zi în oraș", entries.single().description)
    }

    @Test
    fun newMoodsWithAllContextFieldsCanBeSavedAfterMigration() {
        createVersion4Database()

        val database = openWithRoom()
        val newMood = MoodEntry(
            placeName = "Parcul Central",
            moodLabel = "Calm",
            emoji = "😌",
            valence = 0.3f,
            arousal = 0.1f,
            createdAt = 5000L,
            latitude = 46.7694,
            longitude = 23.5898,
            temperature = 1.2,
            apparentTemperature = -2.5,
            humidity = 87,
            precipitation = 0.4,
            cloudCover = 100,
            windSpeed = 12.3,
            weatherCode = 3,
            weatherDescription = "overcast",
            isDay = false,
            hourOfDay = 19,
            timeOfDay = "evening",
            dayOfWeek = 2,
            isWeekend = false,
            season = "winter",
            socialContext = "friends",
            detectedEmotion = "happy",
            detectedConfidence = 0.82f,
            detectionReliability = 0.61f,
            detectedValence = 0.55f,
            detectedArousal = 0.52f,
            probAngry = 0.01f,
            probDisgust = 0.0f,
            probFear = 0.02f,
            probHappy = 0.82f,
            probSad = 0.03f,
            probSurprise = 0.04f,
            probNeutral = 0.08f,
            detectionModel = "mini-Xception (FER-2013)"
        )

        val saved = runBlocking {
            database.moodDao().insertMood(newMood)
            database.moodDao().getAllMoods().first()
        }
        database.close()

        // Cea mai nouă stare e prima (sortare după createdAt descrescător)
        assertEquals(2, saved.size)
        assertEquals(newMood.copy(id = saved.first().id), saved.first())
    }

    @Test
    fun freshInstallCreatesTheSameSchema() {
        // Instalare nouă: Room creează baza direct la versiunea 5, fără migrări.
        val database = Room.inMemoryDatabaseBuilder(context, CityMoodDatabase::class.java).build()

        val mood = MoodEntry(
            placeName = "Test",
            moodLabel = "Happy",
            emoji = "😊",
            valence = 0.5f,
            arousal = 0.5f,
            createdAt = 1L,
            weatherDescription = "rain",
            socialContext = "alone"
        )

        val saved = runBlocking {
            database.moodDao().insertMood(mood)
            database.moodDao().getAllMoods().first()
        }
        database.close()

        assertEquals(mood.copy(id = saved.single().id), saved.single())
    }
}
