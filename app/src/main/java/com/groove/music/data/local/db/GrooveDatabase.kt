package com.groove.music.data.local.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        TrackEntity::class,
        PlaylistEntity::class,
        PlaylistTrackCrossRef::class,
        ListeningHistoryEntity::class,
        SearchHistoryEntity::class,
        CachedLyricsEntity::class,
        TrackMemoryEntity::class,
        PendingCloudEventEntity::class,
        LyricsOffsetEntity::class,
    ],
    version = 6,
    exportSchema = true,
)
abstract class GrooveDatabase : RoomDatabase() {
    abstract fun grooveDao(): GrooveDao
}
