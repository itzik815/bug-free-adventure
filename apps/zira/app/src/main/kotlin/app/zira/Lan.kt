package app.zira

import android.content.Context
import android.net.wifi.WifiManager
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import kotlin.concurrent.thread

/** Finding each other on the same Wi-Fi or hotspot, without typing addresses. */
class Lan(context: Context) {
    private val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    private val multicast = wifi.createMulticastLock("zira").apply { setReferenceCounted(false) }
    @Volatile private var beacon: DatagramSocket? = null
    @Volatile private var ear: DatagramSocket? = null

    /** The address other phones can reach. A hotspot run by this phone wins over the Wi-Fi it is on; mobile data never counts. */
    fun address(): Inet4Address? = interfaces().map { it.first }.firstOrNull()

    private fun interfaces(): List<Pair<Inet4Address, InetAddress?>> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && !it.isPointToPoint && !it.name.startsWith("rmnet") && !it.name.startsWith("ccmni") && !it.name.startsWith("dummy") }
            .sortedBy { n -> listOf("ap", "swlan", "softap", "wlan1", "wlan").indexOfFirst { n.name.startsWith(it) }.let { if (it < 0) 99 else it } }
            .flatMap { n -> n.interfaceAddresses.mapNotNull { a -> (a.address as? Inet4Address)?.takeIf { it.isSiteLocalAddress }?.let { it to a.broadcast } } }
    }.getOrDefault(emptyList())

    fun announce(name: () -> String) {
        stopAnnouncing()
        val s = DatagramSocket().apply { broadcast = true }
        beacon = s
        thread(name = "zira-beacon", isDaemon = true) {
            while (!s.isClosed) {
                val data = JSONObject().put("zira", 1).put("name", name()).toString().toByteArray()
                for ((_, b) in interfaces()) if (b != null) runCatching { s.send(DatagramPacket(data, data.size, b, PORT)) }
                try { Thread.sleep(1000) } catch (_: InterruptedException) { break }
            }
        }
    }
    fun stopAnnouncing() { beacon?.close(); beacon = null }

    fun search(found: (name: String, ip: String) -> Unit) {
        stopSearching()
        val s = runCatching { DatagramSocket(null).apply { reuseAddress = true; broadcast = true; bind(InetSocketAddress(PORT)) } }.getOrNull() ?: return
        ear = s
        multicast.acquire()
        thread(name = "zira-ear", isDaemon = true) {
            val buf = ByteArray(512)
            while (!s.isClosed) runCatching {
                val p = DatagramPacket(buf, buf.size)
                s.receive(p)
                val m = JSONObject(String(p.data, 0, p.length))
                if (m.optInt("zira") == 1) found(m.optString("name").take(20), p.address.hostAddress ?: return@runCatching)
            }
        }
    }
    fun stopSearching() { ear?.close(); ear = null; if (multicast.isHeld) multicast.release() }

    /** The host's screen shows only the end of its address. Same network, so the beginning is the same as ours. */
    fun expand(code: String): String? {
        if (Regex("""\d{1,3}(\.\d{1,3}){3}""").matches(code)) return code
        val n = code.toIntOrNull()?.takeIf { it in 1..254 } ?: return null
        return (address()?.hostAddress ?: return null).substringBeforeLast('.') + "." + n
    }

    companion object { const val PORT = 47801 }
}
