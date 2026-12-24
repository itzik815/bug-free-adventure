package zira

import org.junit.Assert.*
import org.junit.Test
import java.net.URL
import java.security.cert.X509Certificate
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import kotlin.concurrent.thread

class GameServerTest {
    private val trustAll = SSLContext.getInstance("TLS").apply {
        init(null, arrayOf(object : X509TrustManager {
            override fun checkClientTrusted(c: Array<X509Certificate>, a: String) {}
            override fun checkServerTrusted(c: Array<X509Certificate>, a: String) {}
            override fun getAcceptedIssuers() = arrayOf<X509Certificate>()
        }), null)
    }
    private fun open(path: String) = (URL("https://127.0.0.1:47943$path").openConnection() as HttpsURLConnection).apply {
        sslSocketFactory = trustAll.socketFactory; setHostnameVerifier { _, _ -> true }; connectTimeout = 3000; readTimeout = 5000
    }
    private fun LinkedBlockingQueue<String>.until(s: String): String {
        val end = System.nanoTime() + 5_000_000_000
        while (System.nanoTime() < end) poll(200, TimeUnit.MILLISECONDS)?.let { if (s in it) return it }
        throw AssertionError("never got $s")
    }

    @Test fun appPhoneAndBrowserPhoneMeetInOneRoom() {
        val server = GameServer({ p -> if (p == "index.html") "hello".byteInputStream() else if (p == "big.js") "x".repeat(50_000).byteInputStream() else null }, appPort = 47900, webPort = 47943)
        server.listen(byteArrayOf(127, 0, 0, 1))
        try {
            assertEquals("hello", open("/").inputStream.readBytes().decodeToString())
            val big = open("/big.js").apply { setRequestProperty("Accept-Encoding", "gzip, br") }
            assertEquals("gzip", big.contentEncoding); assertTrue(big.contentLength < 1000)
            assertEquals(50_000, java.util.zip.GZIPInputStream(big.inputStream).readBytes().size)
            assertEquals(50_000, open("/big.js").inputStream.readBytes().size)
            assertEquals(404, open("/nope").responseCode)
            assertEquals(404, open("/../x").responseCode)

            val host = LinkedBlockingQueue<String>(); val app = LinkedBlockingQueue<String>(); val web = LinkedBlockingQueue<String>()
            server.connectLocal { host += it }("""{"t":"hello","name":"מארח","key":"h"}""")
            host.until("\"welcome\"")
            val closed = LinkedBlockingQueue<String>()
            val client = GameClient({ app += it }, { closed += "x" }).apply { connect("127.0.0.1", 47900); send("""{"t":"hello","name":"אפליקציה","key":"a"}""") }
            app.until("\"welcome\"")

            val token = "0123456789abcdef0123"
            val sse = open("/api/events?c=$token").apply { readTimeout = 0 }
            val stream = sse.inputStream
            thread(isDaemon = true) { runCatching { stream.bufferedReader().forEachLine { if (it.startsWith("data: ")) web += it.drop(6) } } }
            val post = open("/api/send?c=$token").apply { requestMethod = "POST"; doOutput = true }
            post.outputStream.use { it.write("""{"t":"hello","name":"אייפון","key":"w"}""".toByteArray()) }
            assertEquals(204, post.responseCode)
            web.until("\"welcome\"")
            host.until("אייפון"); app.until("אייפון")
            assertTrue("browser guests are never the host", "\"host\":\"p1\"" in web.until("\"state\""))

            client.close()
            host.until("\"online\":false")
            server.stop()
            assertNull(closed.poll(200, TimeUnit.MILLISECONDS))
        } finally { server.stop() }
    }
}
