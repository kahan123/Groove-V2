package com.groove.music.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.groove.music.data.local.db.GrooveDao
import com.groove.music.data.local.db.GrooveDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .addInterceptor(com.groove.music.data.remote.cloud.SessionWatch)
        .build()

    @Provides
    @Singleton
    fun provideHttpClient(
        okHttpClient: OkHttpClient,
        json: Json,
    ): HttpClient = HttpClient(OkHttp) {
        engine {
            preconfigured = okHttpClient
        }
        install(ContentNegotiation) {
            json(json)
        }
    }

    private val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `track_memories` (
                    `trackId` TEXT NOT NULL PRIMARY KEY,
                    `speed` REAL NOT NULL,
                    `pitch` REAL NOT NULL,
                    `eqPresetName` TEXT,
                    `loopStartMs` INTEGER,
                    `loopEndMs` INTEGER,
                    `updatedAt` INTEGER NOT NULL
                )
                """.trimIndent()
            )
        }
    }

    private val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `pending_cloud_events` (
                    `eventId` TEXT NOT NULL PRIMARY KEY,
                    `kind` TEXT NOT NULL,
                    `payloadJson` TEXT NOT NULL,
                    `createdAt` INTEGER NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_pending_cloud_events_createdAt` ON `pending_cloud_events` (`createdAt`)"
            )
        }
    }

    /** Imported playlists remember their source so they can be refreshed (and repaired). */
    private val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `playlists` ADD COLUMN `sourceProvider` TEXT")
            db.execSQL("ALTER TABLE `playlists` ADD COLUMN `sourceId` TEXT")
            db.execSQL("ALTER TABLE `playlists` ADD COLUMN `sourceUrl` TEXT")
            db.execSQL("ALTER TABLE `playlists` ADD COLUMN `lastSyncedAt` INTEGER NOT NULL DEFAULT 0")
        }
    }

    /** Add dislike state & timestamps to tracks so Smart Queue respects dislikes cleanly. */
    private val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `tracks` ADD COLUMN `isDisliked` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `tracks` ADD COLUMN `dislikedAt` INTEGER NOT NULL DEFAULT 0")
        }
    }

    /** Lyrics timing: per-song fixes in their own table, and the lyrics' recording length in the cache. */
    private val MIGRATION_5_6 = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `lyrics_offsets` (`trackId` TEXT NOT NULL, `offsetMs` INTEGER NOT NULL, " +
                    "`updatedAt` INTEGER NOT NULL, PRIMARY KEY(`trackId`))"
            )
            db.execSQL("ALTER TABLE `cached_lyrics` ADD COLUMN `sourceDurationMs` INTEGER")
        }
    }

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): GrooveDatabase =
        Room.databaseBuilder(
            context,
            GrooveDatabase::class.java,
            "groove.db",
        )
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
            // Never silently wipe a library on upgrade; only an app downgrade may reset the database.
            .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
            .build()

    @Provides
    fun provideGrooveDao(db: GrooveDatabase): GrooveDao = db.grooveDao()

    @Provides
    @Singleton
    fun providePreferencesDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(
            corruptionHandler = androidx.datastore.core.handlers.ReplaceFileCorruptionHandler { androidx.datastore.preferences.core.emptyPreferences() },
            produceFile = { context.preferencesDataStoreFile("user_prefs") }
        )
}
