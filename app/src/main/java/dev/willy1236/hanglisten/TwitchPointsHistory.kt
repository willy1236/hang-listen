package dev.willy1236.hanglisten

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files

internal sealed interface TwitchPointEvent {
    data class BalanceChanged(val change: TwitchPointsLedger.Change) : TwitchPointEvent
    data object BonusClaimed : TwitchPointEvent
    data class WatchFailed(val status: Int) : TwitchPointEvent
}

internal data class TwitchPointRecord(
    val timeMillis: Long,
    val channel: String,
    val pointsName: String,
    val event: TwitchPointEvent,
)

internal class TwitchPointsHistory(private val file: File, private val now: () -> Long = System::currentTimeMillis) {
    private val _records = MutableStateFlow(emptyList<TwitchPointRecord>())
    val records = _records.asStateFlow()
    private var owner: String? = null

    fun open(userId: String) {
        if (owner == userId) return
        owner = userId
        _records.value = emptyList()
        if (!file.exists()) return
        val saved = try {
            DataInputStream(file.inputStream().buffered()).use { input ->
                if (input.readInt() != VERSION || input.readUTF() != userId) null
                else {
                    val count = input.readInt()
                    if (count !in 0..LIMIT) throw IOException("Invalid point history count")
                    List(count) { input.readRecord() }
                }
            }
        } catch (_: IOException) {
            null
        }
        if (saved != null) _records.value = saved
        else Files.deleteIfExists(file.toPath())
    }

    fun record(channel: String, pointsName: String, event: TwitchPointEvent) {
        val userId = owner ?: return
        val next = listOf(TwitchPointRecord(now(), channel, pointsName, event)) + _records.value.take(LIMIT - 1)
        file.writeAtomically { output ->
            val data = DataOutputStream(output)
            data.writeInt(VERSION)
            data.writeUTF(userId)
            data.writeInt(next.size)
            next.forEach { data.writeRecord(it) }
        }
        _records.value = next
    }

    fun clear() {
        Files.deleteIfExists(file.toPath())
        _records.value = emptyList()
    }

    fun signOut() {
        owner = null
        _records.value = emptyList()
        Files.deleteIfExists(file.toPath())
    }

    private fun DataInputStream.readRecord(): TwitchPointRecord {
        val time = readLong()
        val channel = readUTF()
        val name = readUTF()
        val event = when (val tag = readUnsignedByte()) {
            1, 2 -> {
                val reason = if (tag == 1) TwitchPointsLedger.Reason.WATCH else TwitchPointsLedger.Reason.BONUS
                TwitchPointEvent.BalanceChanged(TwitchPointsLedger.Change(readLong(), readLong(), reason))
            }
            3 -> TwitchPointEvent.BonusClaimed
            4 -> TwitchPointEvent.WatchFailed(readInt())
            else -> throw IOException("Unknown point history event")
        }
        return TwitchPointRecord(time, channel, name, event)
    }

    private fun DataOutputStream.writeRecord(record: TwitchPointRecord) {
        writeLong(record.timeMillis)
        writeUTF(record.channel)
        writeUTF(record.pointsName)
        when (val event = record.event) {
            is TwitchPointEvent.BalanceChanged -> {
                writeByte(if (event.change.reason == TwitchPointsLedger.Reason.WATCH) 1 else 2)
                writeLong(event.change.old)
                writeLong(event.change.new)
            }
            TwitchPointEvent.BonusClaimed -> writeByte(3)
            is TwitchPointEvent.WatchFailed -> {
                writeByte(4)
                writeInt(event.status)
            }
        }
    }

    private companion object {
        const val VERSION = 1
        const val LIMIT = 500
    }
}
