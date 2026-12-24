package zira

import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.lang.ref.SoftReference
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPOutputStream
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread

/** One phone's line to the game. Writes happen on their own thread, so one slow phone cannot stall the rest. */
private class Link(val id: String, val isHost: Boolean, val write: (String?) -> Unit, val onClosed: () -> Unit) {
    private val queue = LinkedBlockingQueue<String>(500)
    @Volatile var open = true
    private val worker = thread(start = false, name = "zira-out-$id", isDaemon = true) {
        try {
            while (open) write(queue.poll(2, TimeUnit.SECONDS)) // null = keep-alive
        } catch (_: Exception) {
        } finally { close() }
    }
    fun start() = worker.start()
    fun send(line: String) { if (!queue.offer(line)) close() }
    fun close() { if (open) { open = false; worker.interrupt(); onClosed() } }
}

/**
 * Hosts a [Room] on the local network: raw lines of JSON for phones with the app ([appPort]),
 * and the game itself as an https page for phones without it ([webPort]).
 */
class GameServer(
    private val asset: (path: String) -> InputStream?,
    practice: Boolean = false,
    private val appPort: Int = APP_PORT,
    private val webPort: Int = WEB_PORT,
) {
    private val links = ConcurrentHashMap<String, Link>()
    private val game = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "zira-game").apply { isDaemon = true } }
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "zira-net").apply { isDaemon = true } }
    private val sockets = ConcurrentHashMap.newKeySet<Socket>()
    private val servers = ArrayList<ServerSocket>()
    private val counter = AtomicInteger()
    private val room = Room({ System.nanoTime() / 1_000_000 }, practice) { conn, m -> links[conn]?.send(m.toString()) }

    init {
        game.scheduleWithFixedDelay({ runCatching { room.tick() } }, 100, 100, TimeUnit.MILLISECONDS)
    }

    /** Opens the ports. Throws if another game is already hosted on this phone. */
    fun listen(ip: ByteArray) {
        try {
            serve(ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(appPort)) }, ::appClient)
            val ssl = SelfSigned.context(ip).serverSocketFactory.createServerSocket()
            serve(ssl.apply { reuseAddress = true; bind(InetSocketAddress(webPort)) }, ::webClient)
        } catch (e: Exception) { stop(); throw e }
    }

    /** The host phone itself: no network in between. */
    fun connectLocal(deliver: (String) -> Unit): (String) -> Unit {
        val link = attach("local", true, { if (it != null) deliver(it) }, {})
        return { line -> incoming(link, line) }
    }

    fun stop() {
        servers.forEach { runCatching { it.close() } }
        links.values.forEach { it.close() }
        sockets.forEach { runCatching { it.close() } }
        game.shutdownNow(); pool.shutdownNow()
    }

    private fun serve(s: ServerSocket, handle: (Socket) -> Unit) {
        servers += s
        thread(name = "zira-accept", isDaemon = true) {
            while (!s.isClosed) {
                val c = try { s.accept() } catch (_: Exception) { if (s.isClosed) break else continue }
                if (sockets.size >= MAX_SOCKETS) { runCatching { c.close() }; continue }
                sockets += c
                try {
                    pool.execute {
                        try { c.tcpNoDelay = true; c.soTimeout = 15_000; handle(c) } catch (_: Exception) {
                        } finally { runCatching { c.close() }; sockets -= c }
                    }
                } catch (_: RejectedExecutionException) { break }
            }
        }
    }

    private fun attach(id: String, host: Boolean, write: (String?) -> Unit, closed: () -> Unit): Link {
        lateinit var link: Link
        link = Link(id, host, write) {
            links.remove(id, link)
            onGame { if (links[id] == null) room.disconnect(id) }
            closed()
        }
        links.put(id, link)?.close()
        link.start()
        return link
    }

    private fun onGame(f: () -> Unit) {
        try { game.execute { runCatching(f) } } catch (_: RejectedExecutionException) {}
    }

    private fun incoming(link: Link, line: String) {
        if (!link.open) return
        val m = runCatching { JSONObject(line) }.getOrNull() ?: return
        onGame { if (links[link.id] === link) room.receive(link.id, link.isHost, m) }
    }

    private fun appClient(c: Socket) {
        val input = BufferedInputStream(c.getInputStream()); val out = c.getOutputStream()
        val link = attach("app${counter.incrementAndGet()}", false,
            { out.write(((it ?: "") + "\n").toByteArray()); out.flush() }, { runCatching { c.close() } })
        try { while (true) incoming(link, readLine(input) ?: break) } finally { link.close() }
    }

    // ---- https, just enough of it ----

    private fun webClient(c: Socket) {
        (c as? SSLSocket)?.startHandshake()
        val input = BufferedInputStream(c.getInputStream()); val out = c.getOutputStream()
        while (true) {
            val (method, target) = (readLine(input) ?: return).split(' ').let { if (it.size < 3) return else it[0] to it[1] }
            var length = 0; var zip = false
            while (true) {
                val h = readLine(input) ?: return
                if (h.isEmpty()) break
                if (h.startsWith("accept-encoding:", true)) zip = "gzip" in h.lowercase()
                if (h.startsWith("content-length:", true)) length = h.substringAfter(':').trim().toIntOrNull() ?: return
            }
            if (length !in 0..MAX_LINE) return
            val body = ByteArray(length)
            var n = 0
            while (n < length) { val r = input.read(body, n, length - n); if (r < 0) return; n += r }
            val path = target.substringBefore('?')
            val token = "web" + target.substringAfter("c=", "").take(64)
            when {
                path == "/api/events" && token.length > 18 -> return events(c, out, token)
                path == "/api/send" && method == "POST" -> {
                    val link = links[token]
                    if (link != null) String(body).lineSequence().filter { it.isNotBlank() }.forEach { incoming(link, it) }
                    respond(out, if (link != null) "204 No Content" else "410 Gone", null, ByteArray(0), false)
                }
                method == "GET" || method == "HEAD" -> file(out, path, method == "HEAD", zip)
                else -> respond(out, "405 Method Not Allowed", null, ByteArray(0), false)
            }
        }
    }

    private fun events(c: Socket, out: OutputStream, token: String) {
        out.write(("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nCache-Control: no-store\r\n" +
            "X-Accel-Buffering: no\r\nConnection: close\r\n\r\n: hi\n\n").toByteArray())
        out.flush()
        c.soTimeout = 0
        val link = attach(token, false,
            { out.write((if (it == null) ": \n\n" else "data: $it\n\n").toByteArray()); out.flush() }, { runCatching { c.close() } })
        // Nothing more comes in on this socket; reading returns when the phone goes away.
        try { while (c.getInputStream().read() >= 0) { /* ignore */ } } finally { link.close() }
    }

    // The game is large and Wi-Fi between two phones can be slow. Packed once, then kept while memory allows.
    private val packed = ConcurrentHashMap<String, SoftReference<ByteArray>>()
    private fun pack(path: String, data: ByteArray): ByteArray = synchronized(path.intern()) {
        packed[path]?.get() ?: ByteArrayOutputStream(data.size / 3).also { o -> GZIPOutputStream(o, 16_384).use { it.write(data) } }
            .toByteArray().also { packed[path] = SoftReference(it) }
    }

    private fun file(out: OutputStream, path: String, head: Boolean, zip: Boolean) {
        val p = if (path == "/") "index.html" else path.removePrefix("/")
        val data = if (".." in p || "//" in p) null else asset(p)?.use { it.readBytes() }
        if (data == null) respond(out, "404 Not Found", "text/plain", "404".toByteArray(), head)
        else if (zip && data.size > 1000 && !p.endsWith(".mp3") && !p.endsWith(".woff2")) respond(out, "200 OK", mime(p), pack(p, data), head, gzip = true)
        else respond(out, "200 OK", mime(p), data, head)
    }

    private fun respond(out: OutputStream, status: String, type: String?, data: ByteArray, head: Boolean, gzip: Boolean = false) {
        val h = StringBuilder("HTTP/1.1 $status\r\n")
        if (type != null) h.append("Content-Type: $type\r\n")
        if (!status.startsWith("204")) h.append("Content-Length: ${data.size}\r\n")
        h.append("Cache-Control: no-store\r\n${if (gzip) "Content-Encoding: gzip\r\n" else ""}\r\n")
        out.write(h.toString().toByteArray())
        if (!head) out.write(data)
        out.flush()
    }

    companion object {
        const val APP_PORT = 47800
        const val WEB_PORT = 47843
        private const val MAX_LINE = 16_384
        private const val MAX_SOCKETS = 120

        fun mime(path: String) = when (path.substringAfterLast('.')) {
            "html" -> "text/html; charset=utf-8"
            "js" -> "text/javascript; charset=utf-8"
            "css" -> "text/css; charset=utf-8"
            "wasm" -> "application/wasm"
            "woff2" -> "font/woff2"
            "glb" -> "model/gltf-binary"
            "mp3" -> "audio/mpeg"
            "svg" -> "image/svg+xml"
            "txt" -> "text/plain; charset=utf-8"
            else -> "application/octet-stream"
        }

        /** Reads up to a newline. Null at the end of the stream or when a line is suspiciously long. */
        fun readLine(input: InputStream): String? {
            val b = java.io.ByteArrayOutputStream(256)
            while (true) {
                val c = input.read()
                if (c < 0) return null
                if (c == '\n'.code) return b.toString("UTF-8").trimEnd('\r')
                if (b.size() >= MAX_LINE) return null
                b.write(c)
            }
        }
    }
}

/** A phone with the app that joins someone else's game. */
class GameClient(private val onLine: (String) -> Unit, private val onClosed: () -> Unit) {
    private val socket = Socket()
    private val queue = LinkedBlockingQueue<String>()
    @Volatile private var closed = false

    fun connect(host: String, port: Int = GameServer.APP_PORT) {
        thread(name = "zira-client", isDaemon = true) {
            try {
                socket.connect(InetSocketAddress(InetAddress.getByName(host), port), 4000)
                socket.tcpNoDelay = true
                socket.soTimeout = 7000 // the host sends a keep-alive every 2 seconds
                thread(name = "zira-client-out", isDaemon = true) {
                    try { while (!closed) queue.poll(4, TimeUnit.SECONDS).let { socket.getOutputStream().write(((it ?: "") + "\n").toByteArray()) } }
                    catch (_: Exception) { runCatching { socket.close() } } // the reader notices and reports it
                }
                val input = BufferedInputStream(socket.getInputStream())
                while (true) { val l = GameServer.readLine(input) ?: break; if (l.isNotEmpty()) onLine(l) }
            } catch (_: Exception) {
            } finally { if (!closed) { close(); onClosed() } }
        }
    }
    fun send(line: String) { queue.offer(line) }
    fun close() { closed = true; runCatching { socket.close() } }
}
