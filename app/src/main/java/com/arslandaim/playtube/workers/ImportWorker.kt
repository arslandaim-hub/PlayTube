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
import android.database.sqlite.SQLiteDatabase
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
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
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
        const val TYPE_NEWPIPE_SUBSCRIPTIONS = "newpipe_subscriptions"
        const val TYPE_SYNC_SUBSCRIPTION_METADATA = "sync_subscription_metadata"
        const val UNIQUE_SUBSCRIPTION_METADATA_SYNC = "playtube_subscription_metadata_sync"
        private const val SUBSCRIPTION_DB_BATCH_SIZE = 500
        private const val MAX_NEWPIPE_DB_BYTES = 100L * 1024L * 1024L
        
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
                TYPE_NEWPIPE_SUBSCRIPTIONS -> importNewPipeSubscriptions(uri)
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

        return persistParsedSubscriptions(parsedChannels)
    }

    private suspend fun importNewPipeSubscriptions(uri: Uri): Result {
        updateProgress(0.05f, context.getString(R.string.loading))

        val parsedChannels = when (val extractResult = readNewPipeSubscriptions(uri)) {
            is NewPipeReadResult.Success -> extractResult.subscriptions
            NewPipeReadResult.NotFound -> {
                return Result.failure(
                    Data.Builder()
                        .putString("error", context.getString(R.string.error_newpipe_subscriptions_not_found))
                        .build()
                )
            }
            NewPipeReadResult.Malformed -> {
                return Result.failure(
                    Data.Builder()
                        .putString("error", context.getString(R.string.error_malformed_newpipe_subscriptions))
                        .build()
                )
            }
        }

        return persistParsedSubscriptions(parsedChannels)
    }

    private suspend fun persistParsedSubscriptions(parsedChannels: List<ParsedSubscription>): Result {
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
                        thumbnailUrl = item.thumbnailUrl,
                        subscriberCount = item.subscriberCount,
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

    private sealed class NewPipeReadResult {
        data class Success(val subscriptions: List<ParsedSubscription>) : NewPipeReadResult()
        data object NotFound : NewPipeReadResult()
        data object Malformed : NewPipeReadResult()
    }

    private fun readNewPipeSubscriptions(uri: Uri): NewPipeReadResult {
        val cr = context.contentResolver
        val rawStream = try {
            cr.openInputStream(uri)
        } catch (e: Exception) {
            PTLog.e("ImportWorker", "Unable to open NewPipe subscriptions URI", e)
            return NewPipeReadResult.NotFound
        } ?: return NewPipeReadResult.NotFound

        val type = cr.getType(uri)
        val fileName = getFileName(uri) ?: ""

        return rawStream.use { stream ->
            val buffered = BufferedInputStream(stream)
            buffered.mark(8)
            val header = ByteArray(4)
            val headerRead = buffered.read(header)
            buffered.reset()

            val hasZipMagic = headerRead == 4 &&
                header[0] == 0x50.toByte() &&
                header[1] == 0x4B.toByte() &&
                (
                    (header[2] == 0x03.toByte() && header[3] == 0x04.toByte()) ||
                    (header[2] == 0x05.toByte() && header[3] == 0x06.toByte())
                )

            val isZip = hasZipMagic ||
                type == "application/zip" ||
                type == "application/x-zip-compressed" ||
                uri.path?.endsWith(".zip", ignoreCase = true) == true ||
                fileName.endsWith(".zip", ignoreCase = true)

            if (!isZip) {
                try {
                    NewPipeReadResult.Success(NewPipeSubscriptionParser.parse(buffered))
                } catch (e: Exception) {
                    PTLog.e("ImportWorker", "Failed to parse NewPipe subscriptions JSON", e)
                    NewPipeReadResult.Malformed
                }
            } else {
                readNewPipeSubscriptionsFromZip(uri, buffered)
            }
        }
    }

    private fun readNewPipeSubscriptionsFromZip(uri: Uri, bufferedStream: InputStream): NewPipeReadResult {
        var fallbackJsonEntry: String? = null
        var fallbackDbEntry: String? = null
        var sawMalformedCandidate = false

        try {
            ZipInputStream(bufferedStream).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    val name = entry.name
                    val baseName = name.substringAfterLast('/')
                    if (!entry.isDirectory && !name.contains("__MACOSX")) {
                        when {
                            name.endsWith(".json", ignoreCase = true) -> {
                                if (name.lowercase().contains("subscription")) {
                                    return try {
                                        NewPipeReadResult.Success(NewPipeSubscriptionParser.parse(zip))
                                    } catch (e: Exception) {
                                        PTLog.e("ImportWorker", "Malformed NewPipe subscriptions JSON in ZIP: $name", e)
                                        NewPipeReadResult.Malformed
                                    }
                                }
                                if (fallbackJsonEntry == null) {
                                    fallbackJsonEntry = name
                                }
                            }
                            baseName.equals("newpipe.db", ignoreCase = true) -> {
                                return parseNewPipeDatabaseEntry(zip)
                            }
                            baseName.endsWith(".db", ignoreCase = true) -> {
                                if (fallbackDbEntry == null) {
                                    fallbackDbEntry = name
                                }
                            }
                        }
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        } catch (e: Exception) {
            PTLog.e("ImportWorker", "Failed to scan NewPipe ZIP archive", e)
            return NewPipeReadResult.Malformed
        }

        fallbackJsonEntry?.let { entryName ->
            val entryStream = openZipEntry(uri, entryName)
            if (entryStream != null) {
                val parsed = entryStream.use { zip ->
                    try {
                        NewPipeReadResult.Success(NewPipeSubscriptionParser.parse(zip))
                    } catch (e: Exception) {
                        PTLog.w("ImportWorker", "Fallback JSON in ZIP was not NewPipe subscriptions ($entryName): ${e.message}")
                        sawMalformedCandidate = true
                        null
                    }
                }
                if (parsed != null) return parsed
            }
        }

        fallbackDbEntry?.let { entryName ->
            val entryStream = openZipEntry(uri, entryName)
            if (entryStream != null) {
                return entryStream.use { zip ->
                    parseNewPipeDatabaseEntry(zip)
                }
            }
        }

        return if (sawMalformedCandidate) NewPipeReadResult.Malformed else NewPipeReadResult.NotFound
    }

    private fun parseNewPipeDatabaseEntry(zipStream: InputStream): NewPipeReadResult {
        var tempFile: File? = null
        return try {
            tempFile = copyZipEntryToTempFile(zipStream)
            NewPipeReadResult.Success(parseNewPipeDatabaseFile(tempFile))
        } catch (e: Exception) {
            PTLog.e("ImportWorker", "Failed to read NewPipe database backup", e)
            NewPipeReadResult.Malformed
        } finally {
            tempFile?.let { file ->
                runCatching { file.delete() }
                runCatching { File("${file.absolutePath}-wal").delete() }
                runCatching { File("${file.absolutePath}-shm").delete() }
                runCatching { File("${file.absolutePath}-journal").delete() }
            }
        }
    }

    private fun copyZipEntryToTempFile(zipStream: InputStream): File {
        val tempFile = File.createTempFile("newpipe_import_", ".db", context.cacheDir)
        try {
            FileOutputStream(tempFile).use { output ->
                val buffer = ByteArray(8192)
                var totalBytes = 0L
                while (true) {
                    val read = zipStream.read(buffer)
                    if (read == -1) break
                    totalBytes += read
                    if (totalBytes > MAX_NEWPIPE_DB_BYTES) {
                        throw IllegalArgumentException("NewPipe database exceeds maximum allowed size")
                    }
                    output.write(buffer, 0, read)
                }
            }
            return tempFile
        } catch (e: Exception) {
            runCatching { tempFile.delete() }
            throw e
        }
    }

    private fun parseNewPipeDatabaseFile(dbFile: File): List<ParsedSubscription> {
        val db = SQLiteDatabase.openDatabase(
            dbFile.absolutePath,
            null,
            SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS
        )
        return db.use { sqlite ->
            val columns = HashSet<String>()
            sqlite.rawQuery("PRAGMA table_info(subscriptions)", null).use { cursor ->
                val nameIdx = cursor.getColumnIndex("name")
                while (cursor.moveToNext()) {
                    if (nameIdx >= 0) {
                        cursor.getString(nameIdx)?.lowercase()?.let { columns.add(it) }
                    }
                }
            }

            if (!columns.contains("url")) {
                throw IllegalArgumentException("NewPipe database does not contain a valid subscriptions table")
            }

            val hasServiceId = columns.contains("service_id")
            val hasName = columns.contains("name")
            val hasAvatarUrl = columns.contains("avatar_url")
            val hasSubscriberCount = columns.contains("subscriber_count")

            val selectCols = buildList {
                add("url")
                if (hasServiceId) add("service_id")
                if (hasName) add("name")
                if (hasAvatarUrl) add("avatar_url")
                if (hasSubscriberCount) add("subscriber_count")
            }
            val whereClause = if (hasServiceId) {
                " WHERE service_id = ${NewPipeSubscriptionParser.YOUTUBE_SERVICE_ID}"
            } else {
                ""
            }
            val query = "SELECT ${selectCols.joinToString(", ")} FROM subscriptions$whereClause"

            val byChannelId = LinkedHashMap<String, ParsedSubscription>()
            sqlite.rawQuery(query, null).use { cursor ->
                val urlIdx = cursor.getColumnIndex("url")
                val serviceIdIdx = if (hasServiceId) cursor.getColumnIndex("service_id") else -1
                val nameIdx = if (hasName) cursor.getColumnIndex("name") else -1
                val avatarIdx = if (hasAvatarUrl) cursor.getColumnIndex("avatar_url") else -1
                val subCountIdx = if (hasSubscriberCount) cursor.getColumnIndex("subscriber_count") else -1

                while (cursor.moveToNext()) {
                    val url = if (urlIdx >= 0 && !cursor.isNull(urlIdx)) cursor.getString(urlIdx) else null
                    val serviceId = if (serviceIdIdx >= 0 && !cursor.isNull(serviceIdIdx)) cursor.getInt(serviceIdIdx) else null
                    val name = if (nameIdx >= 0 && !cursor.isNull(nameIdx)) cursor.getString(nameIdx)?.trim().orEmpty() else ""
                    val avatarUrl = if (avatarIdx >= 0 && !cursor.isNull(avatarIdx)) {
                        NewPipeSubscriptionParser.normalizeThumbnailUrl(cursor.getString(avatarIdx))
                    } else {
                        null
                    }
                    val subCount = if (subCountIdx >= 0 && !cursor.isNull(subCountIdx)) {
                        NewPipeSubscriptionParser.normalizeSubscriberCount(cursor.getLong(subCountIdx))
                    } else {
                        null
                    }

                    val channelId = NewPipeSubscriptionParser.extractYouTubeChannelId(url, serviceId) ?: continue
                    NewPipeSubscriptionParser.addDeduplicated(
                        target = byChannelId,
                        candidate = ParsedSubscription(
                            channelId = channelId,
                            title = name,
                            thumbnailUrl = avatarUrl,
                            subscriberCount = subCount
                        )
                    )
                }
            }
            byChannelId.values.toList()
        }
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
