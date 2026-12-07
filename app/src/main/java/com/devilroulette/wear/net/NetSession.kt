package com.devilroulette.wear.net

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.random.Random

/** 联机角色：无 / 房主（权威）/ 访客。 */
enum class NetRole { NONE, HOST, GUEST }

/** 局域网上发现的一间房间。 */
data class HostInfo(
    val code: String,
    val ip: String,
    val port: Int,
    val nick: String,
    val seenMs: Long
)

object NetConfig {
    const val TCP_PORT = 43721
    const val UDP_PORT = 43722
    const val MAGIC = "DRW"
}

/**
 * 零第三方依赖的局域网联机会话。
 *
 * 发现：UDP 定向广播（子网广播 + 255.255.255.255 + 192.168.43.255），
 *       规避部分安卓热点不支持受限广播的问题。
 * 通信：TCP 行分隔文本协议，状态由房主单向广播；心跳检测断线。
 * 所有回调都切回主线程，界面无需处理线程切换。
 */
class NetSession(private val context: Context, private val listener: Listener) {

    interface Listener {
        fun onHosts(hosts: List<HostInfo>) {}
        fun onConnected(role: NetRole) {}
        fun onState(json: JSONObject) {}
        fun onRemoteAction(action: String, value: String) {}
        fun onStatus(text: String) {}
        fun onDisconnected(reason: String) {}
    }

    private val main = Handler(Looper.getMainLooper())
    private val running = AtomicBoolean(false)
    private val writeQueue = LinkedBlockingQueue<String>()
    private val hosts = LinkedHashMap<String, HostInfo>()
    private val threads = ArrayList<Thread>()

    private var role = NetRole.NONE
    private var serverSocket: ServerSocket? = null
    private var clientSocket: Socket? = null
    private var udpSocket: DatagramSocket? = null
    private var peerNick = "对手"
    private var lastPong = System.currentTimeMillis()
    private var myNick = "玩家"
    private var roomCode = ""

    val currentRole: NetRole get() = role
    val currentRoomCode: String get() = roomCode
    val connected: Boolean get() = role != NetRole.NONE && clientSocket?.isConnected == true && clientSocket?.isClosed == false

    // region 对外 API
    fun startDiscover(nick: String) {
        stop()
        running.set(true)
        myNick = nick
        role = NetRole.NONE
        val socket = try {
            DatagramSocket(NetConfig.UDP_PORT).apply {
                reuseAddress = true
                broadcast = true
            }
        } catch (e: Exception) {
            listener.onStatus("发现服务启动失败：${e.message}")
            return
        }
        udpSocket = socket
        spawn("drw-udp") {
            val buf = ByteArray(256)
            while (running.get() && !socket.isClosed) {
                try {
                    val packet = DatagramPacket(buf, buf.size)
                    socket.receive(packet)
                    val msg = String(packet.data, 0, packet.length, StandardCharsets.UTF_8)
                    if (msg.startsWith("${NetConfig.MAGIC}|ADV|")) {
                        val parts = msg.split("|")
                        if (parts.size >= 6) {
                            val ip = parts[2]
                            val port = parts[3].toIntOrNull() ?: NetConfig.TCP_PORT
                            hosts[ip] = HostInfo(parts[1], ip, port, parts[5], System.currentTimeMillis())
                            publishHosts()
                        }
                    } else if (msg == "${NetConfig.MAGIC}|QUERY" && role == NetRole.HOST) {
                        advertiseOnce()
                    }
                } catch (e: Exception) {
                    if (!running.get()) break
                }
            }
        }
        spawn("drw-scan") {
            while (running.get() && !socket.isClosed) {
                val now = System.currentTimeMillis()
                val it = hosts.values.iterator()
                while (it.hasNext()) {
                    if (now - it.next().seenMs > 2600L) it.remove()
                }
                publishHosts()
                sendUdp("${NetConfig.MAGIC}|QUERY")
                Thread.sleep(1200L)
            }
        }
        listener.onStatus("正在搜索同一 Wi-Fi / 热点内的房间…")
    }

    fun startHost(nick: String) {
        stop()
        running.set(true)
        myNick = nick
        role = NetRole.HOST
        roomCode = (1000 + Random.nextInt(9000)).toString()
        val server = try {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(NetConfig.TCP_PORT))
            }
        } catch (e: Exception) {
            listener.onStatus("创建房间失败：${e.message}")
            role = NetRole.NONE
            running.set(false)
            return
        }
        serverSocket = server
        setupUdpForHost()
        spawn("drw-accept") {
            while (running.get() && !server.isClosed) {
                try {
                    val socket = server.accept()
                    if (clientSocket != null && connected) {
                        socket.close()
                        continue
                    }
                    clientSocket = socket
                    lastPong = System.currentTimeMillis()
                    startIo(socket)
                    enqueue("WELCOME|OK|GUEST")
                    main.post { listener.onConnected(NetRole.HOST) }
                } catch (e: Exception) {
                    if (!running.get()) break
                }
            }
        }
        listener.onStatus("房间已创建，等待对手加入…")
    }

    fun join(host: HostInfo, nick: String) {
        stop()
        running.set(true)
        myNick = nick
        role = NetRole.GUEST
        val socket = try {
            Socket().apply {
                connect(InetSocketAddress(host.ip, host.port), 3000)
                tcpNoDelay = true
            }
        } catch (e: Exception) {
            listener.onStatus("连接失败：${e.message}")
            role = NetRole.NONE
            running.set(false)
            return
        }
        clientSocket = socket
        lastPong = System.currentTimeMillis()
        startIo(socket)
        enqueue("HELLO|$nick")
        main.post { listener.onConnected(NetRole.GUEST) }
    }

    fun sendState(json: JSONObject) {
        enqueue("STATE|${json.toString()}")
    }

    fun sendAction(action: String, value: String = "") {
        enqueue("ACT|$action|$value")
    }

    fun stop() {
        running.set(false)
        try { serverSocket?.close() } catch (_: Exception) {}
        try { udpSocket?.close() } catch (_: Exception) {}
        try { clientSocket?.close() } catch (_: Exception) {}
        serverSocket = null
        udpSocket = null
        clientSocket = null
        writeQueue.clear()
        hosts.clear()
        role = NetRole.NONE
        roomCode = ""
    }
    // endregion

    // region UDP 发现
    private fun setupUdpForHost() {
        val socket = try {
            DatagramSocket(NetConfig.UDP_PORT).apply {
                reuseAddress = true
                broadcast = true
            }
        } catch (e: Exception) {
            listener.onStatus("广播不可用，对手可手动输入本机 IP：${localIp()}")
            return
        }
        udpSocket = socket
        spawn("drw-adv") {
            while (running.get() && !socket.isClosed) {
                advertiseOnce()
                Thread.sleep(900L)
            }
        }
        spawn("drw-query") {
            val buf = ByteArray(128)
            while (running.get() && !socket.isClosed) {
                try {
                    val packet = DatagramPacket(buf, buf.size)
                    socket.receive(packet)
                    val msg = String(packet.data, 0, packet.length, StandardCharsets.UTF_8)
                    if (msg == "${NetConfig.MAGIC}|QUERY") advertiseOnce()
                } catch (e: Exception) {
                    if (!running.get()) break
                }
            }
        }
    }

    private fun advertiseOnce() {
        if (role != NetRole.HOST) return
        val msg = "${NetConfig.MAGIC}|ADV|$roomCode|${localIp()}|$NetConfig.TCP_PORT|$myNick"
        sendUdp(msg)
    }

    private fun sendUdp(msg: String) {
        val socket = udpSocket ?: return
        val data = msg.toByteArray(Charsets.UTF_8)
        for (address in broadcastAddresses()) {
            try {
                socket.send(DatagramPacket(data, data.size, InetAddress.getByName(address), NetConfig.UDP_PORT))
            } catch (_: Exception) {
                // 某些 ROM 拒绝受限广播，其他地址仍会尝试
            }
        }
    }

    private fun publishHosts() {
        val snapshot = hosts.values.sortedBy { it.ip }.take(4)
        main.post { listener.onHosts(snapshot) }
    }

    @Suppress("DEPRECATION")
    private fun localIp(): String {
        try {
            val wm = context.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val ip = wm?.connectionInfo?.ipAddress ?: 0
            if (ip != 0) return ipToString(ip)
        } catch (_: Exception) {}
        try {
            val ni = java.net.NetworkInterface.getNetworkInterfaces()
            while (ni.hasMoreElements()) {
                val it = ni.nextElement().inetAddresses
                while (it.hasMoreElements()) {
                    val a = it.nextElement()
                    if (a is java.net.Inet4Address && !a.isLoopbackAddress) return a.hostAddress ?: "127.0.0.1"
                }
            }
        } catch (_: Exception) {}
        return "127.0.0.1"
    }

    @Suppress("DEPRECATION")
    private fun broadcastAddresses(): List<String> {
        val result = ArrayList<String>()
        val ipValue = ipToInt(localIp())
        var mask = 0
        try {
            val wm = context.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            mask = wm?.dhcpInfo?.netmask ?: 0
        } catch (_: Exception) {}
        if (mask != 0 && ipValue != 0) {
            val bc = ipValue or mask.inv()
            if (bc > 0) result.add(ipToString(bc))
        }
        result.add("255.255.255.255")
        result.add("192.168.43.255")
        return result.distinct()
    }

    private fun ipToInt(ip: String): Int {
        val p = ip.split(".")
        if (p.size != 4) return 0
        return try {
            (p[0].toInt() shl 24) or (p[1].toInt() shl 16) or (p[2].toInt() shl 8) or p[3].toInt()
        } catch (_: NumberFormatException) { 0 }
    }

    private fun ipToString(ip: Int): String =
        "${(ip shr 24) and 0xFF}.${(ip shr 16) and 0xFF}.${(ip shr 8) and 0xFF}.${ip and 0xFF}"
    // endregion

    // region TCP I/O
    private fun startIo(socket: Socket) {
        val reader = try {
            BufferedReader(InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))
        } catch (e: Exception) {
            listener.onStatus("读取通道失败：${e.message}")
            return
        }
        spawn("drw-read") {
            try {
                while (running.get() && !socket.isClosed) {
                    val line = reader.readLine() ?: break
                    handleLine(line)
                }
            } catch (e: Exception) {
                if (running.get()) listener.onStatus("连接异常：${e.message}")
            } finally {
                if (running.get()) notifyDisconnected("对手已断开")
            }
        }
        spawn("drw-write") {
            val writer = try {
                java.io.PrintWriter(OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true)
            } catch (e: Exception) {
                listener.onStatus("写入通道失败：${e.message}")
                return@spawn
            }
            while (running.get() && !socket.isClosed) {
                val line = writeQueue.poll(200L, TimeUnit.MILLISECONDS) ?: continue
                try {
                    writer.println(line)
                    if (writer.checkError()) break
                } catch (_: Exception) { break }
            }
        }
        spawn("drw-ping") {
            while (running.get() && !socket.isClosed) {
                try { Thread.sleep(2000L) } catch (_: InterruptedException) { break }
                if (!running.get()) break
                enqueue("PING")
                if (System.currentTimeMillis() - lastPong > 7000L) {
                    notifyDisconnected("连接超时")
                    break
                }
            }
        }
    }

    private fun handleLine(line: String) {
        when {
            line.startsWith("HELLO|") -> {
                peerNick = line.removePrefix("HELLO|")
                main.post { listener.onStatus("对手 $peerNick 已加入") }
            }
            line.startsWith("WELCOME|") -> {
                main.post { listener.onStatus("已连接到房主") }
            }
            line.startsWith("ACT|") -> {
                if (role == NetRole.HOST) {
                    val parts = line.split("|", limit = 3)
                    val action = parts.getOrNull(1) ?: return
                    val value = parts.getOrNull(2) ?: ""
                    main.post { listener.onRemoteAction(action, value) }
                }
            }
            line.startsWith("STATE|") -> {
                if (role == NetRole.GUEST) {
                    try {
                        val json = JSONObject(line.substring(6))
                        main.post { listener.onState(json) }
                    } catch (_: Exception) {}
                }
            }
            line == "PING" -> enqueue("PONG")
            line == "PONG" -> lastPong = System.currentTimeMillis()
            line == "BYE" -> notifyDisconnected("对手退出房间")
        }
    }

    private fun notifyDisconnected(reason: String) {
        if (!running.getAndSet(false)) return
        val wasConnected = role != NetRole.NONE
        stop()
        if (wasConnected) main.post { listener.onDisconnected(reason) }
    }

    private fun enqueue(line: String) {
        if (running.get()) writeQueue.offer(line)
    }

    private fun spawn(name: String, block: () -> Unit) {
        val t = Thread(block, name)
        t.isDaemon = true
        threads.add(t)
        t.start()
    }
    // endregion
}
