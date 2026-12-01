package app.apexview

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.io.IOException
import java.io.Writer
import java.time.Instant
import java.util.concurrent.TimeUnit

/** A replay reads only bytes present at registration; appends belong to the live queue. */
internal class ReplayPrefixInputStream(input: InputStream, private var remaining: Long) : FilterInputStream(input) {
    init { require(remaining >= 0L) }

    override fun read(): Int {
        if (remaining == 0L) return -1
        val value = `in`.read()
        if (value < 0) throw java.io.EOFException("Live timing replay prefix truncated")
        remaining--
        return value
    }
    override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
        if (offset < 0 || length < 0 || offset > bytes.size - length)
            throw IndexOutOfBoundsException()
        if (length == 0) return 0
        if (remaining == 0L) return -1
        val count = `in`.read(bytes, offset, minOf(length.toLong(), remaining).toInt())
        if (count < 0) throw java.io.EOFException("Live timing replay prefix truncated")
        remaining -= count
        return count
    }
    override fun skip(count: Long): Long {
        if (count <= 0L || remaining == 0L) return 0L
        // FileInputStream.skip may seek past physical EOF. Consume bytes
        // instead so a truncated recorded prefix cannot look complete.
        var left = minOf(count, remaining)
        val requested = left
        val scratch = ByteArray(minOf(left, 8192L).toInt())
        while (left > 0L) {
            val consumed = read(scratch, 0, minOf(left, scratch.size.toLong()).toInt())
            if (consumed == 0) { read(); left-- } else left -= consumed
        }
        return requested
    }
    override fun available(): Int = minOf(remaining, `in`.available().toLong()).toInt()
    // A caller must not rewind the underlying file without restoring the
    // exact prefix budget. Replay is intentionally a forward-only stream.
    override fun markSupported() = false
    override fun mark(readlimit: Int) = Unit
    override fun reset(): Unit = throw IOException("Live timing replay prefix is forward-only")
}

/**
 * The one connection to F1's live timing (SignalR over a WebSocket), shared by the viewer and
 * the background recorder, and written to disk as it arrives. Live timing only sends what
 * happens from the moment it's joined, and F1 publishes the session's archive only once it's
 * over, so this recording is the only way to have the cars from before a viewer opened it:
 * with the recorder running from the session's start, all of it.
 *
 * One file, for the session live now. Each line is a topic, its UTC time, whether it's the state
 * on subscribing, and the data. Car speeds aren't kept: they're most of what F1 sends.
 */
object LiveConnection {
    /** One topic's change, or its whole state on subscribing ([opening]). */
    class Message(val topic: String, val data: Any, val utc: Long, val opening: Boolean) {
        // Serialized size is a bounded admission proxy, not a claim about JVM object overhead.
        internal val catchupChars: Long by lazy(LazyThreadSafetyMode.NONE) {
            topic.length.toLong() + data.toString().length + 32L
        }
    }

    interface Listener {
        fun onMessage(message: Message)
        fun onStatus(status: String?)
        /** Live timing moved on to another session: what was sent before belongs to the last one. */
        fun onSessionChanged()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val client = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(15, TimeUnit.SECONDS)
        .build()

    // Connection admission never waits for disk IO. The recording lock owns
    // ordered append, prefix-cut registration and subscriber mailboxes only.
    @Volatile private var job: Job? = null
    @Volatile private var generation = 0L
    private var users = 0
    private val recordingLock = Any()
    private var recordingOwner = Long.MIN_VALUE
    private val listeners = mutableListOf<Listener>()
    private var writer: Writer? = null
    /** The session the file holds (its folder in F1's archive). */
    private var recordedPath: String? = null
    /** Whether the file has its session's state on subscribing yet. */
    private var stateKept = false
    private var status: String? = null

    /** Subscribed, and the file is the session live now: what a listener is given first. */
    @Volatile private var ready = false

    /** A user of the connection; closing the last one disconnects. */
    class Handle internal constructor() {
        private val open = AtomicBoolean(true)
        fun close() {
            if (open.compareAndSet(true, false)) release()
        }
        fun closeAsync() { scope.launch(Dispatchers.IO) { close() } }
    }

    /** Connects (or joins the connection already up). [token] is used until a newer one is saved. */
    // The writer monitor can be held during disk flush or recording migration.
    // Acquire on IO; if dispatch back to the caller is cancelled, retire the
    // acquired reference instead of leaking the connection.
    suspend fun open(context: Context, token: String, userAgent: String): Handle {
        var acquired: Handle? = null
        try {
            return withContext(Dispatchers.IO) {
                acquire(context, token, userAgent).also { acquired = it }
            }
        } catch (error: CancellationException) {
            acquired?.closeAsync()
            throw error
        }
    }

    @Synchronized
    private fun acquire(context: Context, token: String, userAgent: String): Handle {
        users++
        if (job == null) {
            val app = context.applicationContext
            ready = false
            val owner = ++generation
            job = scope.launch(Dispatchers.IO) { run(app, token, userAgent, owner) }
        }
        return Handle()
    }

    private fun release() {
        val retired = synchronized(this) {
            users--
            if (users > 0) return
            val owner = generation
            generation++
            job?.cancel()
            job = null
            ready = false
            owner
        }
        // No lifecycle monitor is held across a blocking flush/close.
        synchronized(recordingLock) {
            if (recordingOwner == retired) retireRecording()
        }
        Log.i(TAG, "disconnected")
    }

    /** recordingLock only. Old-generation retirement cannot close a new writer. */
    private fun retireRecording() {
        listeners.forEach { it.onSessionChanged() }
        listeners.clear()
        runCatching { writer?.close() }
        writer = null
        recordedPath = null
        recording = null
        stateKept = false
        status = null
        recordingOwner = Long.MIN_VALUE
    }

    /** Whether something (the recorder) is keeping the connection up. */
    val connected: Boolean get() = job != null

    /**
     * Gives [listener] everything kept for the session live now, then each message as it comes.
     * Waits for the connection to say which session that is. Call off the main thread: a long
     * session's recording takes a moment to read.
     */
    suspend fun listen(listener: Listener, onReplayComplete: () -> Unit = {}) = withContext(Dispatchers.IO) {
        val queue = LiveCatchupInbox()
        val invalid = AtomicBoolean(false)
        val moved = AtomicBoolean(false)
        var prefix: ReplayPrefixInputStream? = null
        val proxy = object : Listener {
            override fun onMessage(message: Message) {
                if (invalid.get()) return
                if (!queue.offer(LiveCatchupEvent.Data(message), message.catchupChars)) invalid.set(true)
            }
            override fun onStatus(status: String?) {
                if (!invalid.get() && !queue.offer(LiveCatchupEvent.Status(status),
                        (status?.length ?: 0).toLong() + 16L)) invalid.set(true)
            }
            override fun onSessionChanged() {
                moved.set(true)
                invalid.set(true)
                queue.close(IOException("live timing moved on to another session"))
            }
        }
        try {
            var registered = false
            while (!registered) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                synchronized(recordingLock) {
                    if (ready && recordingOwner == generation) {
                        writer?.flush()
                        if (ready && recordingOwner == generation) {
                            val file = recording?.takeIf { it.exists() }
                            if (file != null) prefix = ReplayPrefixInputStream(FileInputStream(file), file.length())
                            listeners += proxy
                            proxy.onStatus(status)
                            registered = true
                        }
                    }
                }
                if (!registered) {
                    listener.onStatus("Connecting to live timing…")
                    delay(250)
                }
            }
            val replayStarted = android.os.SystemClock.elapsedRealtime()
            var lines = 0
            // No connection monitor is held while parsing or delivering the prefix.
            // Messages arriving after its byte boundary are queued in delivery order.
            prefix?.bufferedReader()?.use { reader ->
                while (true) {
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    if (invalid.get()) throw IOException("Live timing replay invalidated; reconnect required")
                    val line = reader.readLine() ?: break
                    parse(line)?.let { listener.onMessage(it); lines++ }
                }
            }
            if (invalid.get()) throw IOException("Live timing replay invalidated; reconnect required")
            Log.i(TAG, "listener given $lines kept messages replayMs=${android.os.SystemClock.elapsedRealtime() - replayStarted}")
            onReplayComplete()
            for (entry in queue.events) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                if (invalid.get()) throw IOException("Live timing catch-up invalidated; reconnect required")
                try {
                    when (val event = entry.event) {
                        is LiveCatchupEvent.Data -> listener.onMessage(event.message)
                        is LiveCatchupEvent.Status -> listener.onStatus(event.status)
                    }
                } finally { queue.consumed(entry) }
            }
        } finally {
            invalid.set(true)
            queue.cancel()
            runCatching { prefix?.close() }
            synchronized(recordingLock) { listeners -= proxy }
            // External callbacks are delivered on the subscriber, not the recording monitor.
            if (moved.get()) listener.onSessionChanged()
        }
    }

    fun unlisten(listener: Listener) {
        synchronized(recordingLock) { listeners -= listener }
    }

    private var recording: File? = null

    private suspend fun run(context: Context, firstToken: String, userAgent: String, owner: Long) = kotlinx.coroutines.coroutineScope {
        synchronized(recordingLock) {
            if (owner != generation) return@coroutineScope
            if (recordingOwner != owner) retireRecording()
            recordingOwner = owner
            ready = false
            recording = File(context.cacheDir, "live/recording.txt")
        }
        launch {
            while (true) {
                delay(FLUSH_MS)
                synchronized(recordingLock) { if (owner == generation && recordingOwner == owner) runCatching { writer?.flush() } }
            }
        }
        while (true) {
            val token = TokenStore.load(context) ?: firstToken
            try {
                setStatus("Connecting to live timing…", owner)
                connectOnce(token, userAgent, owner)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                setStatus("Live timing dropped (${e.message}); reconnecting…", owner)
            }
            delay(RECONNECT_MS)
        }
    }

    private fun setStatus(text: String?, owner: Long) = synchronized(recordingLock) {
        if (owner != generation || recordingOwner != owner) return@synchronized
        status = text
        listeners.forEach { it.onStatus(text) }
    }

    /** One connection, until it closes. */
    private suspend fun connectOnce(token: String, userAgent: String, owner: Long) {
        val negotiated = withContext(Dispatchers.IO) { negotiate(token, userAgent) }
        val inbox = LiveFrameInbox()
        // The token goes in the URL too: browsers can't set headers on a WebSocket, so SignalR
        // servers commonly read it from access_token there.
        val request = Request.Builder()
            .url("$HUB?id=${negotiated.first}&access_token=$token")
            .header("Authorization", "Bearer $token")
            .header("User-Agent", userAgent)
            .apply { negotiated.second?.let { header("Cookie", it) } }
            .build()
        val socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send("""{"protocol":"json","version":1}""" + RS)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (!inbox.offer(text)) webSocket.cancel()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                inbox.close(IOException(response?.let { "HTTP ${it.code}" } ?: t.message ?: "connection failed"))
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                inbox.close(IOException("closed ($code)"))
            }
        })
        try {
            var subscribed = false
            for (frame in inbox.frames) {
                try {
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    for (raw in frame.split(RS)) {
                        if (raw.isBlank()) continue
                        val message = JSONObject(raw)
                        when (message.optInt("type", -1)) {
                            // The handshake's reply is an empty object: now ask for the topics.
                            -1 -> if (!subscribed) {
                                subscribed = true
                                val subscribe = JSONObject()
                                    .put("type", 1)
                                    .put("invocationId", "0")
                                    .put("target", "Subscribe")
                                    .put("arguments", JSONArray().put(JSONArray(TOPICS)))
                                socket.send(subscribe.toString() + RS)
                            }
                            // Changes from before the first state are in it.
                            1 -> if (ready && message.optString("target") == "feed") {
                                val args = message.optJSONArray("arguments") ?: continue
                                val data = args.opt(1) ?: continue
                                deliver(Message(args.optString(0), data, parseUtc(args.optString(2)), false), owner)
                            }
                            3 -> {
                                message.optString("error").takeIf { it.isNotEmpty() }?.let { throw IOException(it) }
                                val state = message.optJSONObject("result") ?: continue
                                Log.i(TAG, "subscribed: " + state.keys().asSequence().joinToString())
                                subscribedTo(state, owner)
                                setStatus(null, owner)
                            }
                            6 -> socket.send("""{"type":6}""" + RS)
                            7 -> throw IOException(message.optString("error").ifEmpty { "the server closed the connection" })
                        }
                    }
                } finally {
                    // The consumer still owns the frame while JSON parsing and
                    // delivery are in progress; retain its admission budget.
                    inbox.consumed(frame)
                }
            }
        } finally {
            inbox.cancel()
            socket.cancel()
        }
    }

    /**
     * The state on subscribing. Carries on the file if it's this session's (the app restarted,
     * or the connection dropped), else starts it afresh.
     */
    private fun subscribedTo(state: JSONObject, owner: Long) {
        val path = state.optJSONObject("SessionInfo")?.optString("Path").orEmpty()
        val now = System.currentTimeMillis()
        synchronized(recordingLock) {
            if (owner != generation || recordingOwner != owner) return
            val file = recording ?: return
            if (recordedPath == null) {
                if (!file.exists()) adoptOldRecording(file, path)
                // First since connecting: what the file on disk holds.
                val kept = runCatching { file.bufferedReader().use { it.readLine() } }.getOrNull()
                recordedPath = kept?.takeIf { it.startsWith(HEADER) }?.removePrefix(HEADER)
                stateKept = recordedPath != null
            }
            if (recordedPath != path || writer == null) {
                val fresh = recordedPath != path
                if (fresh && ready) listeners.forEach { it.onSessionChanged() }
                if (fresh) listeners.clear()
                runCatching { writer?.close() }
                file.parentFile?.mkdirs()
                writer = runCatching { java.io.BufferedWriter(java.io.FileWriter(file, !fresh)) }.getOrNull()
                if (fresh) {
                    runCatching { writer?.write(HEADER + path + '\n') }
                    stateKept = false
                    Log.i(TAG, "recording a new session: $path")
                } else {
                    Log.i(TAG, "recording on: $path (${file.length() / 1024} KB kept)")
                }
                recordedPath = path
            }
            // The first state counts from the start of the stream: the picture is behind the
            // timing, and would otherwise show nothing until it caught up. Later ones (after a
            // drop) are changes like any other.
            val opening = !stateKept
            stateKept = true
            state.keys().forEach { topic -> state.opt(topic)?.let { deliver(Message(topic, it, now, opening), owner) } }
            if (owner == generation && recordingOwner == owner) ready = true
        }
    }

    /**
     * 0.99.1 kept a recording per broadcast, while it was open, in the same lines: one of this
     * session's becomes the recording, so updating mid-session doesn't lose it.
     */
    private fun adoptOldRecording(file: File, path: String) {
        val old = file.parentFile?.listFiles()
            ?.filter { it != file && it.name.endsWith(".txt") && System.currentTimeMillis() - it.lastModified() < 6 * 3_600_000L }
            ?.maxByOrNull { it.lastModified() } ?: return
        runCatching {
            val itsPath = old.bufferedReader().useLines { lines ->
                lines.firstOrNull { it.startsWith("SessionInfo\t") }?.let { parse(it) }
                    ?.let { (it.data as? JSONObject)?.optString("Path") }
            }
            if (itsPath != path) return
            file.outputStream().buffered().use { out ->
                out.write((HEADER + path + '\n').toByteArray())
                old.inputStream().use { it.copyTo(out) }
            }
            Log.i(TAG, "kept 0.99.1's recording of $path (${old.length() / 1024} KB)")
        }.onFailure { Log.w(TAG, "0.99.1's recording: ${it.message}") }
        file.parentFile?.listFiles()?.filter { it != file }?.forEach { it.delete() }
    }

    private fun deliver(message: Message, owner: Long) = synchronized(recordingLock) {
        if (owner != generation || recordingOwner != owner) return@synchronized
        if (message.topic != "CarData.z" && message.topic != "Heartbeat") writer?.let { out ->
            runCatching {
                out.write(message.topic + '\t' + message.utc + '\t' + (if (message.opening) '1' else '0') + '\t' + message.data + '\n')
            }
        }
        listeners.forEach { it.onMessage(message) }
    }

    /** A kept line back into a message; null for the header or anything unreadable. */
    internal fun parse(line: String): Message? {
        if (line.startsWith(HEADER)) return null
        val parts = line.split('\t', limit = 4)
        if (parts.size < 4) return null
        val text = parts[3]
        val data: Any = runCatching {
            when {
                text.startsWith("{") -> JSONObject(text)
                text.startsWith("[") -> JSONArray(text)
                else -> text
            }
        }.getOrNull() ?: return null
        val utc = parts[1].toLongOrNull() ?: return null
        return Message(parts[0], data, utc, parts[2] == "1")
    }

    /** POST /negotiate: the connection token to open the socket with, and any sticky-session cookie. */
    private fun negotiate(token: String, userAgent: String): Pair<String, String?> {
        val request = Request.Builder()
            .url("$HUB/negotiate?negotiateVersion=1")
            .header("Authorization", "Bearer $token")
            .header("User-Agent", userAgent)
            .post(ByteArray(0).toRequestBody())
            .build()
        client.newCall(request).execute().use { response ->
            if (response.code == 401 || response.code == 403) throw IOException("F1's live timing refused the login (HTTP ${response.code})")
            if (!response.isSuccessful) throw IOException("negotiate HTTP ${response.code}")
            val json = JSONObject(response.body?.string().orEmpty())
            val id = json.optString("connectionToken").ifEmpty { json.optString("connectionId") }
            if (id.isEmpty()) throw IOException("no connection token")
            val cookies = response.headers("Set-Cookie").joinToString("; ") { it.substringBefore(';') }.ifEmpty { null }
            return id to cookies
        }
    }

    private fun parseUtc(text: String): Long =
        runCatching { Instant.parse(if (text.endsWith("Z")) text else text + "Z").toEpochMilli() }.getOrDefault(System.currentTimeMillis())

    private const val TAG = "ApexviewLive"
    private const val HUB = "https://livetiming.formula1.com/signalrcore"
    private const val RS = "\u001e"
    private const val HEADER = "#session\t"
    private val TOPICS = listOf(
        "Heartbeat", "Position.z", "CarData.z", "TimingData", "TimingDataF1", "DriverList", "SessionInfo", "SessionStatus", "RaceControlMessages",
        "TeamRadio", "TimingAppData", "WeatherData", "TrackStatus", "LapCount", "ExtrapolatedClock",
    )
    private const val RECONNECT_MS = 5_000L
    private const val FLUSH_MS = 2_000L
}

/** Bound both item count and queued UTF-16 characters. Overflow explicitly
 * fails the socket; the subscriber reconnects and receives a fresh state.
 * Never silently drop individual SignalR deltas. One consumer owns decoding. */
internal class LiveFrameInbox(private val maxFrames: Int = 128, private val maxChars: Long = 8L * 1024 * 1024) {
    val frames = Channel<String>(maxFrames)
    private var chars = 0L
    private var items = 0
    private var closed = false
    @Synchronized fun offer(frame: String): Boolean {
        if (closed) return false
        if (items >= maxFrames || frame.length.toLong() > maxChars - chars || !frames.trySend(frame).isSuccess) {
            close(IOException("Live timing frame queue exceeded its bounded budget"))
            return false
        }
        chars += frame.length
        items++
        return true
    }
    @Synchronized fun consumed(frame: String) {
        chars = (chars - frame.length).coerceAtLeast(0L)
        items = (items - 1).coerceAtLeast(0)
    }
    @Synchronized fun close(error: IOException) { closed = true; frames.close(error) }
    @Synchronized fun cancel() { closed = true; frames.cancel(); chars = 0L; items = 0 }
}

internal sealed interface LiveCatchupEvent {
    data class Data(val message: LiveConnection.Message) : LiveCatchupEvent
    data class Status(val status: String?) : LiveCatchupEvent
}
internal class LiveCatchupInbox(private val maxItems: Int = 8192, private val maxChars: Long = 4L * 1024 * 1024) {
    internal data class Entry(val event: LiveCatchupEvent, val chars: Long)
    val events = Channel<Entry>(maxItems)
    private var items = 0
    private var chars = 0L
    private var closed = false
    @Synchronized fun offer(event: LiveCatchupEvent, weight: Long): Boolean {
        if (closed) return false
        if (items >= maxItems || weight < 0 || weight > maxChars - chars || !events.trySend(Entry(event, weight)).isSuccess) {
            close(IOException("Live timing catch-up exceeded bounded item/character budget; reconnect required"))
            return false
        }
        chars += weight; items++
        return true
    }
    @Synchronized fun consumed(entry: Entry) {
        chars = (chars - entry.chars).coerceAtLeast(0L); items = (items - 1).coerceAtLeast(0)
    }
    @Synchronized fun close(error: IOException) { closed = true; events.close(error) }
    @Synchronized fun cancel() { closed = true; events.cancel(); chars = 0L; items = 0 }
}
