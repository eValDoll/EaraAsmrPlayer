package com.asmr.player.data.remote.download

import android.content.Context
import android.util.AtomicFile
import com.asmr.player.nas.LibraryWorkspace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONException
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FilterOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.BitSet

internal data class DownloadArchiveEntry(val relativePath: String, val size: Long?)

internal data class DownloadArchiveActiveFile(
    val index: Int,
    val sent: Long,
    val speed: Long,
)

internal class DownloadArchiveSnapshot(
    val entries: List<DownloadArchiveEntry>,
    val activeFile: DownloadArchiveActiveFile? = null,
    private val completed: BitSet = BitSet(),
) {
    fun isComplete(index: Int): Boolean = completed[index]
    fun completedFiles(): BitSet = completed.clone() as BitSet
}

internal object DownloadArchiveFiles {
    private data class Activity(
        val transfers: Map<Long, DownloadArchiveSnapshot> = emptyMap(),
        val revision: Long = 0,
    )

    private val activity = MutableStateFlow(Activity())

    fun observe(context: Context, itemId: Long) = activity
        .map { it.transfers[itemId] to it.revision }
        .distinctUntilChanged()
        .map { (live) -> live ?: read(context, itemId) }
        .flowOn(Dispatchers.IO)

    fun clear(context: Context, itemId: Long) {
        file(context, itemId, "entries").delete()
        file(context, itemId, "progress").delete()
        activity.update { it.copy(revision = it.revision + 1) }
    }

    suspend fun track(
        context: Context,
        itemId: Long,
        entries: List<DownloadArchiveEntry>,
        transfer: suspend (DownloadArchiveTransfer) -> Unit,
    ) {
        val previous = read(context, itemId)?.takeIf { it.entries == entries }
        if (previous == null) {
            val encoded = JSONArray()
            entries.forEach { entry ->
                encoded.put(JSONArray().put(entry.relativePath).put(entry.size ?: org.json.JSONObject.NULL))
            }
            file(context, itemId, "progress").delete()
            file(context, itemId, "entries").writeBytes(encoded.toString().toByteArray(Charsets.UTF_8))
        }
        val save = { completed: BitSet, current: DownloadArchiveActiveFile? ->
            val bytes = ByteArrayOutputStream()
            DataOutputStream(bytes).use { output ->
                val done = completed.toByteArray()
                output.writeInt(done.size)
                output.write(done)
                output.writeInt(current?.index ?: -1)
                output.writeLong(current?.sent ?: 0L)
            }
            file(context, itemId, "progress").writeBytes(bytes.toByteArray())
        }
        val tracker = DownloadArchiveTransfer(entries, previous?.completedFiles() ?: BitSet(), save) { snapshot ->
            activity.update { it.copy(transfers = it.transfers + (itemId to snapshot)) }
        }
        tracker.report()
        try {
            transfer(tracker)
        } finally {
            try {
                tracker.checkpoint()
            } finally {
                activity.update { it.copy(transfers = it.transfers - itemId) }
            }
        }
    }

    private fun read(context: Context, itemId: Long): DownloadArchiveSnapshot? {
        val entries = try {
            val data = JSONArray(file(context, itemId, "entries").readFully().toString(Charsets.UTF_8))
            List(data.length()) { index ->
                val entry = data.getJSONArray(index)
                DownloadArchiveEntry(entry.getString(0), if (entry.isNull(1)) null else entry.getLong(1))
            }
        } catch (_: IOException) {
            return null
        } catch (_: JSONException) {
            return null
        }
        return try {
            DataInputStream(file(context, itemId, "progress").openRead().buffered()).use { input ->
                val size = input.readInt()
                if (size !in 0..((entries.size + 7) / 8)) return DownloadArchiveSnapshot(entries)
                val completed = BitSet.valueOf(ByteArray(size).also(input::readFully))
                val index = input.readInt()
                val sent = input.readLong()
                val current = if (index in entries.indices) DownloadArchiveActiveFile(index, sent, 0L) else null
                DownloadArchiveSnapshot(entries, current, completed)
            }
        } catch (_: IOException) {
            DownloadArchiveSnapshot(entries)
        }
    }

    private fun file(context: Context, itemId: Long, suffix: String): AtomicFile =
        AtomicFile(File(context.filesDir, "${LibraryWorkspace.name("download-archive-files")}/$itemId.$suffix"))

    private fun AtomicFile.writeBytes(bytes: ByteArray) {
        val output = startWrite()
        try {
            output.write(bytes)
            finishWrite(output)
        } catch (error: IOException) {
            failWrite(output)
            throw error
        }
    }
}

internal class DownloadArchiveTransfer(
    private val entries: List<DownloadArchiveEntry>,
    private val completed: BitSet,
    private val save: (BitSet, DownloadArchiveActiveFile?) -> Unit,
    private val publish: (DownloadArchiveSnapshot) -> Unit,
) {
    private var current: DownloadArchiveActiveFile? = null
    private var lastUpdate = 0L
    private var lastCheckpoint = System.nanoTime()
    private var lastSent = 0L
    private var sent = 0L

    fun report() = publish(DownloadArchiveSnapshot(entries, current, completed.clone() as BitSet))

    fun pending(index: Int) {
        if (!completed[index]) return
        completed.clear(index)
        report()
    }

    fun start(index: Int) {
        completed.clear(index)
        current = DownloadArchiveActiveFile(index, 0L, 0L)
        lastUpdate = System.nanoTime()
        lastSent = 0L
        sent = 0L
        report()
    }

    fun completed(index: Int) {
        if (completed[index] && current?.index != index) return
        completed.set(index)
        if (current?.index == index) current = null
        report()
        if (System.nanoTime() - lastCheckpoint >= 1_000_000_000L) checkpoint()
    }

    fun checkpoint() {
        save(completed, current?.copy(sent = sent))
        lastCheckpoint = System.nanoTime()
    }

    fun counting(destination: OutputStream): OutputStream = object : FilterOutputStream(destination) {
        override fun write(value: Int) {
            out.write(value)
            addBytes(1)
        }

        override fun write(buffer: ByteArray, offset: Int, length: Int) {
            out.write(buffer, offset, length)
            addBytes(length)
        }
    }

    private fun addBytes(count: Int) {
        val file = checkNotNull(current)
        sent += count
        val now = System.nanoTime()
        val elapsed = (now - lastUpdate) / 1_000_000L
        if (elapsed >= 1_000L || sent == entries[file.index].size) {
            val speed = if (sent == entries[file.index].size) 0L else (sent - lastSent) * 1_000L / elapsed.coerceAtLeast(1L)
            current = file.copy(sent = sent, speed = speed)
            lastSent = sent
            lastUpdate = now
            report()
        }
    }
}
