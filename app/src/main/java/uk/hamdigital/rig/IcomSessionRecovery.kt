package uk.hamdigital.rig

import android.content.Context
import android.net.Network
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import uk.hamdigital.icom.IComPacketTypes

internal data class IcomStreamCheckpoint(
    val localId: Int = 0,
    val remoteId: Int = 0,
    val localPort: Int = 0,
    val remotePort: Int = 0,
    val trackedSeq: Short = 0,
    val innerSeq: Short = 0,
    val civAddress: Int = 0,
)

internal data class IcomSessionCheckpoint(
    val host: String,
    val port: Int,
    val localId: Int,
    val remoteId: Int,
    val localPort: Int,
    val localToken: Short,
    val rigToken: Int,
    val nextTrackedSeq: Short,
    val nextInnerSeq: Short,
    val lastSeenAtMs: Long,
    val pttWasActive: Boolean,
    val civ: IcomStreamCheckpoint?,
    val audio: IcomStreamCheckpoint?,
)

internal object IcomSessionRecovery {
    private const val PREFS = "icom_session_recovery"
    private const val KEY_INDEX = "targets"
    private const val FIELD_HOST = "host"
    private const val FIELD_PORT = "port"
    private const val FIELD_LOCAL_ID = "local_id"
    private const val FIELD_REMOTE_ID = "remote_id"
    private const val FIELD_LOCAL_PORT = "local_port"
    private const val FIELD_LOCAL_TOKEN = "local_token"
    private const val FIELD_RIG_TOKEN = "rig_token"
    private const val FIELD_TRACKED_SEQ = "tracked_seq"
    private const val FIELD_INNER_SEQ = "inner_seq"
    private const val FIELD_LAST_SEEN = "saved_at"
    private const val FIELD_PTT_ACTIVE = "ptt_active"
    private const val FIELD_CIV_LOCAL_ID = "civ_local_id"
    private const val FIELD_CIV_REMOTE_ID = "civ_remote_id"
    private const val FIELD_CIV_LOCAL_PORT = "civ_local_port"
    private const val FIELD_CIV_REMOTE_PORT = "civ_remote_port"
    private const val FIELD_CIV_TRACKED_SEQ = "civ_tracked_seq"
    private const val FIELD_CIV_INNER_SEQ = "civ_inner_seq"
    private const val FIELD_CIV_ADDRESS = "civ_address"
    private const val FIELD_AUDIO_LOCAL_ID = "audio_local_id"
    private const val FIELD_AUDIO_REMOTE_ID = "audio_remote_id"
    private const val FIELD_AUDIO_LOCAL_PORT = "audio_local_port"
    private const val FIELD_AUDIO_REMOTE_PORT = "audio_remote_port"
    private const val MAX_AGE_MS = 15 * 60_000L
    private const val TOUCH_INTERVAL_MS = 60_000L

    private val lastTouchByKey = mutableMapOf<String, Long>()

    internal fun checkpointFresh(lastSeenAtMs: Long, nowMs: Long, maxAgeMs: Long = MAX_AGE_MS): Boolean =
        lastSeenAtMs > 0L && nowMs >= lastSeenAtMs && nowMs - lastSeenAtMs <= maxAgeMs

    internal fun disconnectPacket(localId: Int, remoteId: Int): ByteArray =
        IComPacketTypes.ControlPacket.toBytes(IComPacketTypes.CMD_DISCONNECT, 0, localId, remoteId)

    internal fun tokenDeletePacket(
        localId: Int,
        remoteId: Int,
        localToken: Short,
        rigToken: Int,
        trackedSeq: Short,
        innerSeq: Short,
    ): ByteArray =
        IComPacketTypes.TokenPacket.getTokenPacketData(
            trackedSeq,
            localId,
            remoteId,
            IComPacketTypes.TOKEN_TYPE_DELETE,
            innerSeq,
            localToken,
            rigToken,
        )

    internal fun civClosePacket(stream: IcomStreamCheckpoint): ByteArray =
        IComPacketTypes.OpenClosePacket.toBytes(
            stream.trackedSeq,
            stream.localId,
            stream.remoteId,
            stream.innerSeq,
            0x00,
        )

    internal fun civPttOffPacket(stream: IcomStreamCheckpoint): ByteArray {
        val address = stream.civAddress.takeIf { it in 1..255 } ?: Ic705.civAddress
        val civ = byteArrayOf(
            0xFE.toByte(), 0xFE.toByte(), address.toByte(), 0xE0.toByte(),
            0x1C, 0x00, 0x00, 0xFD.toByte(),
        )
        return IComPacketTypes.CivPacket.setCivData(
            stream.trackedSeq,
            stream.localId,
            stream.remoteId,
            stream.innerSeq,
            civ,
        )
    }

    @Synchronized
    fun record(
        context: Context,
        host: String,
        port: Int,
        localId: Int,
        remoteId: Int,
        localPort: Int,
        localToken: Short,
        rigToken: Int,
        trackedSeq: Short,
        innerSeq: Short,
        pttActive: Boolean,
        civ: IcomStreamCheckpoint?,
        audio: IcomStreamCheckpoint?,
    ) {
        if (localId == 0 || remoteId == 0) return
        val normalized = host.trim().lowercase()
        val key = targetKey(normalized, port, localId)
        val now = System.currentTimeMillis()
        val p = prefs(context)
        val index = p.getStringSet(KEY_INDEX, emptySet()).orEmpty().toMutableSet().apply { add(key) }
        val editor = p.edit()
            .putStringSet(KEY_INDEX, index)
            .putString(field(key, FIELD_HOST), normalized)
            .putInt(field(key, FIELD_PORT), port)
            .putInt(field(key, FIELD_LOCAL_ID), localId)
            .putInt(field(key, FIELD_REMOTE_ID), remoteId)
            .putInt(field(key, FIELD_LOCAL_PORT), localPort)
            .putInt(field(key, FIELD_LOCAL_TOKEN), localToken.toInt())
            .putInt(field(key, FIELD_RIG_TOKEN), rigToken)
            .putInt(field(key, FIELD_TRACKED_SEQ), trackedSeq.toInt())
            .putInt(field(key, FIELD_INNER_SEQ), innerSeq.toInt())
            .putLong(field(key, FIELD_LAST_SEEN), now)
            .putBoolean(field(key, FIELD_PTT_ACTIVE), pttActive)
        putCiv(editor, key, civ)
        putAudio(editor, key, audio)
        editor.commit()
        lastTouchByKey[key] = now
    }

    /** Refresh a healthy session's expiry and live sequence counters at most once a minute. */
    @Synchronized
    fun touch(
        context: Context,
        host: String,
        port: Int,
        localId: Int,
        remoteId: Int,
        localToken: Short,
        rigToken: Int,
        trackedSeq: Short,
        innerSeq: Short,
        pttActive: Boolean,
        civ: IcomStreamCheckpoint?,
        audio: IcomStreamCheckpoint?,
    ) {
        val p = prefs(context)
        val key = findKeys(context, host, normalizeEndpoint = null, port = port)
            .firstOrNull { candidate ->
                p.getInt(field(candidate, FIELD_LOCAL_ID), 0) == localId &&
                    p.getInt(field(candidate, FIELD_REMOTE_ID), 0) == remoteId
            } ?: return
        val now = System.currentTimeMillis()
        if (now - (lastTouchByKey[key] ?: 0L) < TOUCH_INTERVAL_MS) return
        val editor = p.edit()
            .putInt(field(key, FIELD_LOCAL_TOKEN), localToken.toInt())
            .putInt(field(key, FIELD_RIG_TOKEN), rigToken)
            .putInt(field(key, FIELD_TRACKED_SEQ), trackedSeq.toInt())
            .putInt(field(key, FIELD_INNER_SEQ), innerSeq.toInt())
            .putLong(field(key, FIELD_LAST_SEEN), now)
            .putBoolean(field(key, FIELD_PTT_ACTIVE), pttActive)
        putCiv(editor, key, civ)
        putAudio(editor, key, audio)
        editor.commit()
        lastTouchByKey[key] = now
    }

    @Synchronized
    fun clear(context: Context, host: String? = null, port: Int? = null) {
        val p = prefs(context)
        val index = p.getStringSet(KEY_INDEX, emptySet()).orEmpty().toMutableSet()
        val keys = if (host != null && port != null) {
            findKeys(context, host, normalizeEndpoint = null, port = port)
        } else {
            index.toList()
        }
        val editor = p.edit()
        for (key in keys) {
            index.remove(key)
            lastTouchByKey.remove(key)
            removeFields(editor, key)
        }
        editor.putStringSet(KEY_INDEX, index).commit()
    }

    fun releasePrevious(
        context: Context,
        host: String,
        endpoint: String,
        port: Int,
        network: Network?,
    ): Boolean {
        val checkpoints = loadMatching(context, host, endpoint, port)
        if (checkpoints.isEmpty()) return false
        val address = InetAddress.getByName(endpoint)
        var sentAny = false
        for (saved in checkpoints) {
            val controlPackets = listOf(
                tokenDeletePacket(
                    saved.localId,
                    saved.remoteId,
                    saved.localToken,
                    saved.rigToken,
                    saved.nextTrackedSeq,
                    saved.nextInnerSeq,
                ),
                tokenDeletePacket(
                    saved.localId,
                    saved.remoteId,
                    saved.localToken,
                    saved.rigToken,
                    saved.nextTrackedSeq,
                    saved.nextInnerSeq,
                ),
                disconnectPacket(saved.localId, saved.remoteId),
                disconnectPacket(saved.localId, saved.remoteId),
                disconnectPacket(saved.localId, saved.remoteId),
            )
            if (sendPackets(address, saved.localPort, port, controlPackets, network)) sentAny = true
            saved.civ?.takeIf { it.localId != 0 && it.remoteId != 0 }?.let { civ ->
                if (saved.pttWasActive) {
                    val pttOff = civPttOffPacket(civ)
                    val pttOffPackets = listOf(pttOff, pttOff, pttOff)
                    if (sendPackets(address, civ.localPort, civ.remotePort, pttOffPackets, network)) sentAny = true
                }
                val civPackets = listOf(
                    civClosePacket(civ),
                    civClosePacket(civ),
                    disconnectPacket(civ.localId, civ.remoteId),
                    disconnectPacket(civ.localId, civ.remoteId),
                )
                if (sendPackets(address, civ.localPort, civ.remotePort, civPackets, network)) sentAny = true
            }
            saved.audio?.takeIf { it.localId != 0 && it.remoteId != 0 }?.let { audio ->
                val audioPackets = listOf(
                    disconnectPacket(audio.localId, audio.remoteId),
                    disconnectPacket(audio.localId, audio.remoteId),
                )
                if (sendPackets(address, audio.localPort, audio.remotePort, audioPackets, network)) sentAny = true
            }
        }
        if (sentAny) Thread.sleep(500L)
        return sentAny
    }

    private fun sendPackets(
        address: InetAddress,
        localPort: Int,
        remotePort: Int,
        packets: List<ByteArray>,
        network: Network?,
    ): Boolean {
        if (localPort !in 1..65535 || remotePort !in 1..65535) return false
        var socket: DatagramSocket? = null
        return try {
            socket = DatagramSocket(null).apply {
                reuseAddress = true
                bind(InetSocketAddress(localPort))
            }
            network?.let { runCatching { it.bindSocket(socket) } }
            for (packet in packets) {
                socket.send(DatagramPacket(packet, packet.size, address, remotePort))
                Thread.sleep(45L)
            }
            true
        } catch (_: Exception) {
            false
        } finally {
            runCatching { socket?.close() }
        }
    }

    private fun loadMatching(context: Context, host: String, endpoint: String, port: Int): List<IcomSessionCheckpoint> {
        val now = System.currentTimeMillis()
        val result = mutableListOf<IcomSessionCheckpoint>()
        for (key in findKeys(context, host, endpoint, port)) {
            val saved = loadKey(context, key)
            if (saved == null) continue
            if (!checkpointFresh(saved.lastSeenAtMs, now)) {
                removeKey(context, key)
            } else {
                result += saved
            }
        }
        return result.sortedByDescending { it.lastSeenAtMs }
    }

    private fun findKeys(context: Context, host: String, normalizeEndpoint: String?, port: Int): List<String> {
        val p = prefs(context)
        val normalizedHost = host.trim().lowercase()
        val endpointHost = normalizeEndpoint?.let { runCatching { InetAddress.getByName(it).hostAddress?.lowercase() }.getOrNull() }
        val index = p.getStringSet(KEY_INDEX, emptySet()).orEmpty().toSet()
        return index.filter { key ->
            val savedHost = p.getString(field(key, FIELD_HOST), "")?.trim()?.lowercase().orEmpty()
            val savedPort = p.getInt(field(key, FIELD_PORT), 0)
            savedPort == port && (savedHost == normalizedHost || (endpointHost != null && savedHost == endpointHost))
        }
    }

    private fun removeKey(context: Context, key: String) {
        val p = prefs(context)
        val index = p.getStringSet(KEY_INDEX, emptySet()).orEmpty().toMutableSet().apply { remove(key) }
        val editor = p.edit().putStringSet(KEY_INDEX, index)
        removeFields(editor, key)
        editor.commit()
    }

    private fun loadKey(context: Context, key: String): IcomSessionCheckpoint? {
        val p = prefs(context)
        val host = p.getString(field(key, FIELD_HOST), "")?.trim().orEmpty()
        val port = p.getInt(field(key, FIELD_PORT), 0)
        val localId = p.getInt(field(key, FIELD_LOCAL_ID), 0)
        val remoteId = p.getInt(field(key, FIELD_REMOTE_ID), 0)
        if (host.isBlank() || port !in 1..65535 || localId == 0 || remoteId == 0) return null
        return IcomSessionCheckpoint(
            host = host,
            port = port,
            localId = localId,
            remoteId = remoteId,
            localPort = p.getInt(field(key, FIELD_LOCAL_PORT), 0).coerceIn(0, 65535),
            localToken = p.getInt(field(key, FIELD_LOCAL_TOKEN), 0).toShort(),
            rigToken = p.getInt(field(key, FIELD_RIG_TOKEN), 0),
            nextTrackedSeq = p.getInt(field(key, FIELD_TRACKED_SEQ), 0).toShort(),
            nextInnerSeq = p.getInt(field(key, FIELD_INNER_SEQ), 0).toShort(),
            lastSeenAtMs = p.getLong(field(key, FIELD_LAST_SEEN), 0L),
            pttWasActive = p.getBoolean(field(key, FIELD_PTT_ACTIVE), false),
            civ = loadCiv(p, key),
            audio = loadAudio(p, key),
        )
    }

    private fun putCiv(editor: android.content.SharedPreferences.Editor, key: String, civ: IcomStreamCheckpoint?) {
        if (civ == null) return
        editor.putInt(field(key, FIELD_CIV_LOCAL_ID), civ.localId)
            .putInt(field(key, FIELD_CIV_REMOTE_ID), civ.remoteId)
            .putInt(field(key, FIELD_CIV_LOCAL_PORT), civ.localPort)
            .putInt(field(key, FIELD_CIV_REMOTE_PORT), civ.remotePort)
            .putInt(field(key, FIELD_CIV_TRACKED_SEQ), civ.trackedSeq.toInt())
            .putInt(field(key, FIELD_CIV_INNER_SEQ), civ.innerSeq.toInt())
            .putInt(field(key, FIELD_CIV_ADDRESS), civ.civAddress)
    }

    private fun putAudio(editor: android.content.SharedPreferences.Editor, key: String, audio: IcomStreamCheckpoint?) {
        if (audio == null) return
        editor.putInt(field(key, FIELD_AUDIO_LOCAL_ID), audio.localId)
            .putInt(field(key, FIELD_AUDIO_REMOTE_ID), audio.remoteId)
            .putInt(field(key, FIELD_AUDIO_LOCAL_PORT), audio.localPort)
            .putInt(field(key, FIELD_AUDIO_REMOTE_PORT), audio.remotePort)
    }

    private fun loadCiv(p: android.content.SharedPreferences, key: String): IcomStreamCheckpoint? {
        val localId = p.getInt(field(key, FIELD_CIV_LOCAL_ID), 0)
        val remoteId = p.getInt(field(key, FIELD_CIV_REMOTE_ID), 0)
        if (localId == 0 || remoteId == 0) return null
        return IcomStreamCheckpoint(
            localId = localId,
            remoteId = remoteId,
            localPort = p.getInt(field(key, FIELD_CIV_LOCAL_PORT), 0).coerceIn(0, 65535),
            remotePort = p.getInt(field(key, FIELD_CIV_REMOTE_PORT), 0).coerceIn(0, 65535),
            trackedSeq = p.getInt(field(key, FIELD_CIV_TRACKED_SEQ), 0).toShort(),
            innerSeq = p.getInt(field(key, FIELD_CIV_INNER_SEQ), 0).toShort(),
            civAddress = p.getInt(field(key, FIELD_CIV_ADDRESS), 0),
        )
    }

    private fun loadAudio(p: android.content.SharedPreferences, key: String): IcomStreamCheckpoint? {
        val localId = p.getInt(field(key, FIELD_AUDIO_LOCAL_ID), 0)
        val remoteId = p.getInt(field(key, FIELD_AUDIO_REMOTE_ID), 0)
        if (localId == 0 || remoteId == 0) return null
        return IcomStreamCheckpoint(
            localId = localId,
            remoteId = remoteId,
            localPort = p.getInt(field(key, FIELD_AUDIO_LOCAL_PORT), 0).coerceIn(0, 65535),
            remotePort = p.getInt(field(key, FIELD_AUDIO_REMOTE_PORT), 0).coerceIn(0, 65535),
        )
    }

    private fun removeFields(editor: android.content.SharedPreferences.Editor, key: String) {
        for (name in listOf(
            FIELD_HOST, FIELD_PORT, FIELD_LOCAL_ID, FIELD_REMOTE_ID, FIELD_LOCAL_PORT,
            FIELD_LOCAL_TOKEN, FIELD_RIG_TOKEN, FIELD_TRACKED_SEQ, FIELD_INNER_SEQ, FIELD_LAST_SEEN, FIELD_PTT_ACTIVE,
            FIELD_CIV_LOCAL_ID, FIELD_CIV_REMOTE_ID, FIELD_CIV_LOCAL_PORT, FIELD_CIV_REMOTE_PORT,
            FIELD_CIV_TRACKED_SEQ, FIELD_CIV_INNER_SEQ, FIELD_CIV_ADDRESS,
            FIELD_AUDIO_LOCAL_ID, FIELD_AUDIO_REMOTE_ID, FIELD_AUDIO_LOCAL_PORT, FIELD_AUDIO_REMOTE_PORT,
        )) editor.remove(field(key, name))
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun targetKey(host: String, port: Int, localId: Int) = "$host|$port|$localId"
    private fun field(key: String, name: String) = "$key.$name"
}
