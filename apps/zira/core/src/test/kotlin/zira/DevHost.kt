package zira

import java.io.File
import java.net.InetAddress

/**
 * A real host without a phone: serves the page, and plays the part of the app's bridge over stdin/stdout,
 * one line of JSON each way.
 */
fun main(args: Array<String>) {
    val www = File(args[0])
    val ip = InetAddress.getByName(args.getOrElse(1) { "127.0.0.1" })
    val server = GameServer({ p -> File(www, p).takeIf { it.isFile }?.inputStream() })
    server.listen(ip.address)
    val send = server.connectLocal { println("> $it") }
    println("https://${ip.hostAddress}:${GameServer.WEB_PORT}/")
    while (true) send(readlnOrNull() ?: break)
    server.stop()
}
