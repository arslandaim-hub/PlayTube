/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface RelatedGraphDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEdges(edges: List<RelatedGraphEntity>)

    @Query("SELECT * FROM related_graph_edges ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getRecentEdges(limit: Int = 300): List<RelatedGraphEntity>

    @Query("SELECT COUNT(DISTINCT candidateVideoId) FROM related_graph_edges")
    fun getDistinctCandidateCountFlow(): Flow<Int>

    @Query("DELETE FROM related_graph_edges WHERE candidateVideoId = :videoId OR sourceVideoId = :videoId")
    suspend fun deleteByVideoId(videoId: String)

    @Query("DELETE FROM related_graph_edges WHERE uploaderName = :uploaderName OR (:uploaderUrl IS NOT NULL AND uploaderUrl = :uploaderUrl)")
    suspend fun deleteByUploader(uploaderName: String, uploaderUrl: String?)

    @Query(
        """
        DELETE FROM related_graph_edges
        WHERE edgeKey NOT IN (
            SELECT edgeKey FROM related_graph_edges ORDER BY timestamp DESC LIMIT :maxEdges
        )
        """
    )
    suspend fun pruneToLimit(maxEdges: Int = 320)

    @Query("DELETE FROM related_graph_edges")
    suspend fun clearAll()

    @Query("DELETE FROM related_graph_edges")
    fun clearAllSync()
}
