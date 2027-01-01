package jp.mikan3nd.yohaku

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

internal data class SavedSetlogClip(
    val id: String,
    val file: File,
    val capturedAtMillis: Long,
    val message: String,
)

/** Private app-storage index for short clips. Files here are never inserted into MediaStore. */
internal object SetlogClipRepository {
    private const val DIRECTORY = "setlog/clips"
    private const val INDEX_FILE = "setlog/clips-index.json"
    private val lock = Any()

    fun newClipFile(context: Context, capturedAtMillis: Long): File {
        val directory = File(context.filesDir, DIRECTORY)
        check(directory.exists() || directory.mkdirs()) { "2秒ログの保存先を作成できません" }
        return File(directory, "clip_${capturedAtMillis}_${System.nanoTime()}.mp4")
    }

    fun list(context: Context): List<SavedSetlogClip> = synchronized(lock) {
        readEntries(context).sortedBy { it.capturedAtMillis }
    }

    fun save(context: Context, file: File, capturedAtMillis: Long): SavedSetlogClip = synchronized(lock) {
        val directory = File(context.filesDir, DIRECTORY).canonicalFile
        val canonicalFile = file.canonicalFile
        require(canonicalFile.parentFile == directory && canonicalFile.isFile && canonicalFile.length() > 0L) {
            "保存済み2秒ログ動画を確認できません"
        }
        val clip = SavedSetlogClip(
            id = canonicalFile.nameWithoutExtension,
            file = canonicalFile,
            capturedAtMillis = capturedAtMillis,
            message = "",
        )
        val entries = readEntries(context).filterNot { it.id == clip.id } + clip
        writeEntries(context, entries)
        clip
    }

    fun updateMessages(context: Context, messagesById: Map<String, String>) = synchronized(lock) {
        if (messagesById.isEmpty()) return@synchronized
        val entries = readEntries(context).map { clip ->
            val edited = messagesById[clip.id] ?: return@map clip
            clip.copy(message = edited.take(80))
        }
        writeEntries(context, entries)
    }

    private fun readEntries(context: Context): List<SavedSetlogClip> {
        val atomicFile = AtomicFile(File(context.filesDir, INDEX_FILE))
        val json = runCatching { atomicFile.openRead().bufferedReader(Charsets.UTF_8).use { it.readText() } }.getOrNull()
            ?: return recoverEntries(context)
        return runCatching {
            val rows = JSONObject(json).getJSONArray("clips")
            buildList {
                for (index in 0 until rows.length()) {
                    val row = rows.optJSONObject(index) ?: continue
                    val id = row.optString("id").takeIf { it.matches(Regex("[A-Za-z0-9_.-]+")) } ?: continue
                    val file = File(File(context.filesDir, DIRECTORY), "$id.mp4")
                    if (!file.isFile || file.length() <= 0L) continue
                    val capturedAt = row.optLong("capturedAtMillis", file.lastModified()).takeIf { it > 0L } ?: file.lastModified()
                    add(SavedSetlogClip(id, file, capturedAt, row.optString("message").take(80)))
                }
            }
        }.getOrNull() ?: recoverEntries(context)
    }

    private fun recoverEntries(context: Context): List<SavedSetlogClip> {
        val directory = File(context.filesDir, DIRECTORY)
        val filenamePattern = Regex("^clip_(\\d+)_\\d+\\.mp4$")
        return directory.listFiles().orEmpty().mapNotNull { file ->
            if (!file.isFile || file.length() <= 0L) return@mapNotNull null
            val match = filenamePattern.matchEntire(file.name) ?: return@mapNotNull null
            val capturedAt = match.groupValues[1].toLongOrNull()?.takeIf { it > 0L } ?: file.lastModified().takeIf { it > 0L }
                ?: return@mapNotNull null
            SavedSetlogClip(file.nameWithoutExtension, file, capturedAt, "")
        }.sortedBy { it.capturedAtMillis }
    }

    private fun writeEntries(context: Context, entries: List<SavedSetlogClip>) {
        val indexFile = File(context.filesDir, INDEX_FILE)
        indexFile.parentFile?.let { check(it.exists() || it.mkdirs()) { "2秒ログの情報を保存できません" } }
        val atomicFile = AtomicFile(indexFile)
        var stream: java.io.FileOutputStream? = null
        try {
            stream = atomicFile.startWrite()
            val json = JSONObject().put("version", 1).put("clips", JSONArray().apply {
                entries.sortedBy { it.capturedAtMillis }.forEach { clip ->
                    put(JSONObject()
                        .put("id", clip.id)
                        .put("capturedAtMillis", clip.capturedAtMillis)
                        .put("message", clip.message.take(80)))
                }
            })
            stream.write(json.toString().toByteArray(Charsets.UTF_8))
            atomicFile.finishWrite(stream)
        } catch (error: Exception) {
            stream?.let { atomicFile.failWrite(it) }
            throw error
        }
    }
}
