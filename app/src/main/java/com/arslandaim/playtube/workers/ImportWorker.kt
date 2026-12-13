/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.workers

import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.Data
import androidx.work.workDataOf
import com.arslandaim.playtube.data.local.HistoryEntity
import com.arslandaim.playtube.data.local.PlayTubeDatabase
import com.arslandaim.playtube.data.local.SubscriptionEntity
import com.arslandaim.playtube.domain.usecase.SyncSubscriptionMetadataUseCase
import com.arslandaim.playtube.R
import android.util.JsonReader
import android.util.JsonToken
import com.arslandaim.playtube.data.repository.TakeoutHistoryItem
import com.arslandaim.playtube.data.repository.TakeoutSubtitle
import com.arslandaim.playtube.utils.PTLog
import com.arslandaim.playtube.utils.PlayTubeError
import com.arslandaim.playtube.utils.VideoUtils
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.*
import java.io.InputStream
import java.io.InputStreamReader
import java.util.zip.ZipInputStream

@HiltWorker
class ImportWorker @AssistedInject constructor(
    @Assisted private val context: Context,
    @Assisted params: WorkerParameters,
    private val database: PlayTubeDatabase,
    private val syncSubscriptionMetadataUseCase: SyncSubscriptionMetadataUseCase
) : CoroutineWorker(context, params) {

    companion object {
        const val KEY_URI = "uri"
        const val KEY_TYPE = "type"
        const val TYPE_HISTORY = "history"
        const val TYPE_SUBSCRIPTIONS = "subscriptions"
        const val TYPE_SYNC_SUBSCRIPTION_METADATA = "sync_subscription_metadata"
        const val UNIQUE_SUBSCRIPTION_METADATA_SYNC = "playtube_subscription_metadata_sync"
        private const val SUBSCRIPTION_DB_BATCH_SIZE = 500
        
        const val PROGRESS_KEY = "progress"
        const val STATUS_KEY = "status"
        const val COUNT_KEY = "count"
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val type = inputData.getString(KEY_TYPE) ?: return@withContext Result.failure()

        try {
            if (type == TYPE_SYNC_SUBSCRIPTION_METADATA) {
                syncSubscriptionMetadataUseCase()
                return@withContext Result.success()
            }

            val uriString = inputData.getString(KEY_URI) ?: return@withContext Result.failure()
            val uri = Uri.parse(uriString)

            when (type) {
                TYPE_HISTORY -> importHistory(uri)
                TYPE_SUBSCRIPTIONS -> importSubscriptions(uri)
                else -> Result.failure()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            PTLog.e("ImportWorker", "Import failed", e)
            Result.failure(Data.Builder().putString("error", PlayTubeError.fromThrowable(e).getMessage()).build())
        }
    }

    private suspend fun importHistory(uri: Uri): Result {
        updateProgress(0f, context.getString(R.string.loading))
        
        var importedCount = 0
        var malformedCount = 0
        val inputStream = getWatchHistoryStream(uri)
            ?: return Result.failure(Data.Builder().putString("error", context.getString(R.string.error_history_not_found)).build())

        inputStream.use { stream ->
            JsonReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
                try {
                    reader.isLenient = true
                    reader.beginArray()

                    val batchSize = 100
                    val currentBatch = mutableListOf<HistoryEntity>()

                    while (reader.hasNext()) {
                        if (isStopped) return Result.retry()

                        try {
                            val item = readTakeoutHistoryItem(reader)

                            if (item != null) {
                                val videoId = VideoUtils.extractVideoId(item.titleUrl)

                                if (videoId.isNotBlank() && item.title != null) {
                                    val entity = HistoryEntity(
                                        videoId = videoId,
                                        title = item.title.removePrefix("Watched "),
                                        thumbnailUrl = VideoUtils.getBestThumbnailUrl(videoId),
                                        uploaderName = item.subtitles?.firstOrNull()?.name ?: "Unknown",
                                        timestamp = parseTakeoutTime(item.time)
                                    )
                                    currentBatch.add(entity)
                                }
                            }
                        } catch (e: Exception) {
                            malformedCount++
                            PTLog.e("ImportWorker", "Malformed history item skipped", e)
                            try { reader.skipValue() } catch (_: Exception) {}
                            continue
                        }

                        if (currentBatch.size >= batchSize) {
                            database.historyDao().insertAllIgnoreSync(currentBatch)
                            importedCount += currentBatch.size
                            currentBatch.clear()
                            updateProgress(0.5f, context.getString(R.string.importing_items, importedCount))
                        }
                    }

                    if (currentBatch.isNotEmpty()) {
                        database.historyDao().insertAllIgnoreSync(currentBatch)
                        importedCount += currentBatch.size
                    }

                    reader.endArray()
                } catch (e: Exception) {
                    PTLog.e("ImportWorker", "History parsing error", e)
                    return Result.failure(Data.Builder().putString("error", context.getString(R.string.error_malformed_history)).build())
                }
            }
        }

        return Result.success(Data.Builder().putInt(COUNT_KEY, importedCount).build())
    }

    private fun readTakeoutHistoryItem(reader: JsonReader): TakeoutHistoryItem? {
        if (reader.peek() != JsonToken.BEGIN_OBJECT) {
            reader.skipValue()
            return null
        }
        var title: String? = null
        var titleUrl: String? = null
        var subtitles: List<TakeoutSubtitle>? = null
        var time: String? = null

        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "title" -> title = readNullableString(reader)
                "titleUrl" -> titleUrl = readNullableString(reader)
                "time" -> time = readNullableString(reader)
                "subtitles" -> subtitles = readTakeoutSubtitles(reader)
                else -> reader.skipValue()
            }
        }
        reader.endObject()
        return TakeoutHistoryItem(title = title, titleUrl = titleUrl, subtitles = subtitles, time = time)
    }

    private fun readTakeoutSubtitles(reader: JsonReader): List<TakeoutSubtitle>? {
        if (reader.peek() == JsonToken.NULL) {
            reader.nextNull()
            return null
        }
        if (reader.peek() != JsonToken.BEGIN_ARRAY) {
            reader.skipValue()
            return null
        }
        val result = mutableListOf<TakeoutSubtitle>()
        reader.beginArray()
        while (reader.hasNext()) {
            if (reader.peek() == JsonToken.BEGIN_OBJECT) {
                var name: String? = null
                reader.beginObject()
                while (reader.hasNext()) {
                    when (reader.nextName()) {
                        "name" -> name = readNullableString(reader)
                        else -> reader.skipValue()
                    }
                }
                reader.endObject()
                result.add(TakeoutSubtitle(name = name))
            } else {
                reader.skipValue()
            }
        }
        reader.endArray()
        return result
    }

    private fun readNullableString(reader: JsonReader): String? {
        return if (reader.peek() == JsonToken.NULL) {
            reader.nextNull()
            null
        } else {
            reader.nextString()
        }
    }

    private suspend fun importSubscriptions(uri: Uri): Result {
        updateProgress(0.05f, context.getString(R.string.loading))
        
        val inputStream = getSubscriptionsStream(uri)
            ?: return Result.failure(Data.Builder().putString("error", context.getString(R.string.error_subscriptions_not_found)).build())

        val parsedChannels = try {
            inputStream.use { stream ->
                SubscriptionCsvParser.parse(stream)
            }
        } catch (e: Exception) {
            PTLog.e("ImportWorker", "Failed to parse subscriptions CSV", e)
            return Result.failure(Data.Builder().putString("error", context.getString(R.string.error_malformed_csv)).build())
        }

        if (parsedChannels.isEmpty()) {
            return Result.success(Data.Builder().putInt(COUNT_KEY, 0).build())
        }

        val totalCount = parsedChannels.size
        updateProgress(0.5f, "Saving $totalCount channels...")

        val existingById = database.subscriptionDao()
            .getAllSubscriptionsStatic()
            .associateBy { it.channelId }

        val newEntities = ArrayList<SubscriptionEntity>(totalCount)
        val nameRepairs = ArrayList<Pair<String, String>>()

        for (item in parsedChannels) {
            if (isStopped) return Result.retry()

            val existing = existingById[item.channelId]
            if (existing == null) {
                newEntities.add(
                    SubscriptionEntity(
                        channelId = item.channelId,
                        name = item.title.ifBlank { "Unknown Channel" },
                        thumbnailUrl = null,
                        subscriberCount = null,
                        notificationsEnabled = true
                    )
                )
            } else if (
                item.title.isNotBlank() &&
                (existing.name.isBlank() || existing.name == "Unknown Channel" || existing.name.startsWith("UC"))
            ) {
                nameRepairs.add(item.channelId to item.title)
            }
        }

        // Fast single-transaction bulk insert (preserves existing notificationsEnabled & cached metadata)
        database.runInTransaction {
            val dao = database.subscriptionDao()
            newEntities.chunked(SUBSCRIPTION_DB_BATCH_SIZE).forEach { batch ->
                dao.insertAllIgnoreSync(batch)
            }
            nameRepairs.forEach { (channelId, title) ->
                dao.updateNameSync(channelId, title)
            }
        }

        updateProgress(1f, "Imported $totalCount channels")

        // Enqueue lightweight background metadata enrichment (avatars & subscriber counts)
        // so large imports finish instantly while channel visuals populate silently in the background.
        enqueueBackgroundMetadataSync()

        return Result.success(Data.Builder().putInt(COUNT_KEY, totalCount).build())
    }

    private fun enqueueBackgroundMetadataSync() {
        runCatching {
            val syncRequest = OneTimeWorkRequestBuilder<ImportWorker>()
                .setInputData(workDataOf(KEY_TYPE to TYPE_SYNC_SUBSCRIPTION_METADATA))
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_SUBSCRIPTION_METADATA_SYNC,
                ExistingWorkPolicy.REPLACE,
                syncRequest
            )
        }.onFailure { e ->
            PTLog.w("ImportWorker", "Could not enqueue background subscription metadata sync: ${e.message}")
        }
    }
    
    private fun getSubscriptionsStream(uri: Uri): InputStream? {
        val cr = context.contentResolver
        val type = cr.getType(uri)
        val fileName = getFileName(uri) ?: ""
        val isZip = type == "application/zip" ||
            type == "application/x-zip-compressed" ||
            uri.path?.endsWith(".zip", ignoreCase = true) == true ||
            fileName.endsWith(".zip", ignoreCase = true)

        if (!isZip) {
            val isCsvMime = type == "text/csv" ||
                type == "text/comma-separated-values" ||
                type == "application/csv" ||
                type == "text/plain"
            return if (fileName.endsWith("csv", ignoreCase = true) || isCsvMime) {
                cr.openInputStream(uri)
            } else {
                null
            }
        }

        // Single-pass ZIP scan: return immediately as soon as we hit Takeout's *subscriptions*.csv
        // instead of scanning a multi-gigabyte Takeout archive twice.
        var zip: ZipInputStream? = null
        return try {
            val rawStream = cr.openInputStream(uri) ?: return null
            zip = ZipInputStream(rawStream)
            var fallbackEntryName: String? = null
            var entry = zip.nextEntry
            while (entry != null) {
                val name = entry.name
                if (!entry.isDirectory && !name.contains("__MACOSX") && name.endsWith(".csv", ignoreCase = true)) {
                    if (name.lowercase().contains("subscriptions")) {
                        return zip // Caller closes this stream via inputStream.use { ... }
                    }
                    if (fallbackEntryName == null) {
                        fallbackEntryName = name
                    }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
            zip.close()
            zip = null

            fallbackEntryName?.let { openZipEntry(uri, it) }
        } catch (e: Exception) {
            runCatching { zip?.close() }
            null
        }
    }

    private fun getWatchHistoryStream(uri: Uri): InputStream? {
        val cr = context.contentResolver
        val type = cr.getType(uri)
        val isZip = type == "application/zip" ||
            uri.path?.endsWith(".zip", ignoreCase = true) == true ||
            type == "application/x-zip-compressed"

        if (!isZip) {
            val fileName = getFileName(uri) ?: ""
            return if (fileName.endsWith("json", ignoreCase = true)) {
                cr.openInputStream(uri)
            } else {
                null
            }
        }

        return try {
            val rawStream = cr.openInputStream(uri) ?: return null
            val watchByName = mutableListOf<String>()
            val watchByContent = mutableListOf<String>()
            val jsonFallback = mutableListOf<String>()
            ZipInputStream(rawStream).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    val name = entry.name
                    if (name.endsWith(".json", ignoreCase = true)) {
                        jsonFallback.add(name)
                        if (isWatchHistoryFileName(name)) {
                            watchByName.add(name)
                        } else if (isWatchHistoryJson(zip)) {
                            watchByContent.add(name)
                        }
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }

            val chosen = watchByName.firstOrNull()
                ?: watchByContent.firstOrNull()
                ?: jsonFallback.firstOrNull()
                ?: return null
            openZipEntry(uri, chosen)
        } catch (e: Exception) {
            null
        }
    }

    private fun openZipEntry(uri: Uri, entryName: String): ZipInputStream? {
        val zip = try {
            val rawStream = context.contentResolver.openInputStream(uri) ?: return null
            ZipInputStream(rawStream)
        } catch (e: Exception) {
            return null
        }
        return try {
            var entry = zip.nextEntry
            while (entry != null) {
                if (entry.name == entryName) return zip
                zip.closeEntry()
                entry = zip.nextEntry
            }
            zip.close()
            null
        } catch (e: Exception) {
            runCatching { zip.close() }
            null
        }
    }

    private fun isWatchHistoryFileName(name: String): Boolean {
        val lower = name.lowercase()
        return lower.contains("watch-history") ||
            (lower.contains("watch") && lower.contains("history"))
    }

    private fun isWatchHistoryJson(stream: InputStream): Boolean {
        return try {
            val reader = JsonReader(InputStreamReader(stream, Charsets.UTF_8))
            reader.isLenient = true
            reader.beginArray()
            var watchLike = 0
            var searchLike = 0
            var count = 0
            while (reader.hasNext() && count < 30) {
                reader.beginObject()
                var hasSubtitles = false
                var hasDescription = false
                var hasDetails = false
                while (reader.hasNext()) {
                    when (reader.nextName()) {
                        "subtitles" -> {
                            hasSubtitles = true
                            reader.skipValue()
                        }
                        "description" -> {
                            hasDescription = true
                            reader.skipValue()
                        }
                        "details" -> {
                            hasDetails = true
                            reader.skipValue()
                        }
                        else -> reader.skipValue()
                    }
                }
                reader.endObject()
                if (hasSubtitles && !hasDescription && !hasDetails) {
                    watchLike++
                } else if (hasDescription || hasDetails) {
                    searchLike++
                }
                count++
            }
            watchLike >= searchLike && watchLike > 0
        } catch (e: Exception) {
            false
        }
    }

    private fun getFileName(uri: Uri): String? {
        var result: String? = null
        if (uri.scheme == "content") {
            val cursor = context.contentResolver.query(uri, null, null, null, null)
            cursor?.use {
                if (it.moveToFirst()) {
                    val index = it.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (index != -1) result = it.getString(index)
                }
            }
        }
        if (result == null) {
            result = uri.path
            val cut = result?.lastIndexOf('/') ?: -1
            if (cut != -1) result = result?.substring(cut + 1)
        }
        return result
    }

    private fun parseTakeoutTime(time: String?): Long {
        if (time == null) return System.currentTimeMillis()
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                java.time.Instant.parse(time).toEpochMilli()
            } else {
                System.currentTimeMillis()
            }
        } catch (e: Exception) {
            System.currentTimeMillis()
        }
    }

    private suspend fun updateProgress(progress: Float, status: String) {
        val data = Data.Builder()
            .putFloat(PROGRESS_KEY, progress)
            .putString(STATUS_KEY, status)
            .build()
        setProgress(data)
        runCatching {
            setForeground(createForegroundInfo(status, (progress * 100).toInt()))
        }.onFailure { e ->
            PTLog.w("ImportWorker", "Could not promote import worker to foreground: ${e.message}")
        }
    }

    private fun createForegroundInfo(status: String, progress: Int): ForegroundInfo {
        val notification = NotificationCompat.Builder(context, "download_channel")
            .setContentTitle("Importing Data")
            .setContentText(status)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .setProgress(100, progress, false)
            .build()
        
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(2, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(2, notification)
        }
    }
}
