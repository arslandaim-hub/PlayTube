/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.local

import androidx.room.TypeConverter
import com.arslandaim.playtube.domain.model.VideoItem
import kotlinx.serialization.json.Json

class Converters {
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        encodeDefaults = true
        isLenient = true
    }

    @TypeConverter
    fun fromVideoItemList(value: List<VideoItem>?): String? {
        if (value == null) return null
        return json.encodeToString(value)
    }

    @TypeConverter
    fun toVideoItemList(value: String?): List<VideoItem>? {
        if (value == null) return null
        return try {
            json.decodeFromString<List<VideoItem>>(value)
        } catch (e: Exception) {
            com.arslandaim.playtube.utils.PTLog.e("Converters", "Failed to deserialize VideoItem list", e)
            emptyList()
        }
    }

    @TypeConverter
    fun fromMissionStatus(status: MissionStatus): String = status.name

    @TypeConverter
    fun toMissionStatus(name: String): MissionStatus =
        runCatching { MissionStatus.valueOf(name) }.getOrDefault(MissionStatus.FAILED)

    @TypeConverter
    fun fromChunkType(type: ChunkType): String = type.name

    @TypeConverter
    fun toChunkType(name: String): ChunkType =
        runCatching { ChunkType.valueOf(name) }.getOrDefault(ChunkType.VIDEO)
}
