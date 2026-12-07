package com.devilroulette.wear.net

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.os.NetworkOnMainThreadException
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.BindException
import java.net.ConnectException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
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
 *
 * 重要：所有阻塞网络操作（socket 创建/绑定/连接/读写）都在 daemon 工作线程执行。
 * 对外 API 只在主线程做轻量状态切换，回调统一切回主线程。
 * generation 序号用于丢弃「停止/重开」后仍可能到达的旧线程回调。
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
    private val disconnecting = AtomicBoolean(false)
    private val generation = AtomicInteger(0)
    private val writeQueue = LinkedBlockingQueue<String>()
    private val hosts = LinkedHashMap<String, HostInfo>()
    private val threads = CopyOnWriteArrayList<Thread>()

    @Volatile private var role = NetRole.NONE
    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var clientSocket: Socket? = null
    @Volatile private var udpSocket: DatagramSocket? = null
    @Volatile private var peerNick = "对手"
    @Volatile private var lastPong = System.currentTimeMillis()
    @Volatile private var myNick = "玩家"
    @Volatile private var roomCode = ""
    @Volatile private var hostTcpPort = NetConfig.TCP_PORT

    val currentRole: NetRole get() = role
    val currentRoomCode: String get() = roomCode
    val connected: Boolean get() = role != NetRole.NONE && clientSocket?.isConnected == true && clientSocket?.isClosed == false

    /** 同一代会话才允许继续干活 / 回调。 */
    private fun current(gen: Int) = generation.get() == gen
    private fun active(gen: Int) = running.get() && current(gen)

    // region 对外 API（主线程可安全调用，不执行阻塞网络操作）
    fun startDiscover(nick: String) {
        stop()
        disconnecting.set(false)
        val gen = generation.get()
        running.set(true)
        myNick = nick
        role = NetRole.NONE
        main.post { if (current(gen)) listener.onStatus("正在搜索同一 Wi-Fi / 热点内的房间…") }
        spawn("drw-init-discover", gen) {
            val socket = try {
                DatagramSocket(NetConfig.UDP_PORT).apply {
                    reuseAddress = true
                    broadcast = true
                }
            } catch (e: Exception) {
                if (current(gen)) {
                    val text = "发现服务启动失败：${describe(e)}"
                    main.post { if (current(gen)) listener.onStatus(text) }
                }
                return@spawn
            }
            if (!active(gen)) {
                closeQuietly(socket)
                return@spawn
            }
            udpSocket = socket

            spawn("drw-udp", gen) {
                val buf = ByteArray(256)
                while (active(gen) && !socket.isClosed) {
                    try {
                        val packet = DatagramPacket(buf, buf.size)
                        socket.receive(packet)
                        val msg = String(packet.data, 0, packet.length, StandardCharsets.UTF_8)
                        if (msg.startsWith("${NetConfig.MAGIC}|ADV|")) {
                            // 广播格式：DRW|ADV|房间码|IP|端口|昵称
                            val parts = msg.split("|")
                            if (parts.size >= 6) {
                                val code = parts[2]
                                val advertisedIp = parts[3]
                                val port = parts[4].toIntOrNull()?.takeIf { it in 1..65535 } ?: NetConfig.TCP_PORT
                                // 广播包源地址一定可达；房主自报 IP 可能是 VPN/热点虚拟网卡，优先用源地址
                                val sourceIp = packet.address?.hostAddress
                                val ip = if (isUsableIp(sourceIp)) sourceIp!! else advertisedIp
                                if (isUsableIp(ip)) {
                                    synchronized(hosts) {
                                        hosts[ip] = HostInfo(code, ip, port, parts[5], System.currentTimeMillis())
                                    }
                                    publishHosts(gen)
                                }
                            }
                        } else if (msg == "${NetConfig.MAGIC}|QUERY" && role == NetRole.HOST) {
                            advertiseOnce(gen)
                        }
                    } catch (e: Exception) {
                        if (!active(gen)) break
                        sleepQuietly(80L)
                    }
                }
            }

            spawn("drw-scan", gen) {
                while (active(gen) && !socket.isClosed) {
                    publishHosts(gen)
                    sendUdp("${NetConfig.MAGIC}|QUERY", gen)
                    sleepQuietly(1200L)
                }
            }
        }
    }

    fun startHost(nick: String) {
        stop()
        disconnecting.set(false)
        val gen = generation.get()
        running.set(true)
        myNick = nick
        role = NetRole.HOST
        roomCode = (1000 + Random.nextInt(9000)).toString()
        spawn("drw-init-host", gen) {
            // 固定端口被占用时回退到系统分配的空闲端口，并在广播里告知真实端口
            var server: ServerSocket? = try {
                ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(NetConfig.TCP_PORT))
                }
            } catch (e: Exception) {
                try {
                    ServerSocket().apply {
                        reuseAddress = true
                        bind(InetSocketAddress(0))
                    }
                } catch (e2: Exception) {
                    if (current(gen)) {
                        val text = "创建房间失败：${describe(e2)}"
                        main.post { if (current(gen)) listener.onStatus(text) }
                    }
                    return@spawn
                }
            }
            if (!active(gen)) {
                closeQuietly(server)
                return@spawn
            }
            hostTcpPort = server!!.localPort
            serverSocket = server

            val ip = localIp()
            if (current(gen)) {
                val text = "房间已创建（IP $ip），等待对手加入…"
                main.post { if (current(gen)) listener.onStatus(text) }
            }
            setupUdpForHost(gen)

            spawn("drw-accept", gen) {
                while (active(gen) && !server.isClosed) {
                    try {
                        val socket = server.accept()
                        if (!active(gen)) {
                            closeQuietly(socket)
                            break
                        }
                        if (clientSocket != null && connected) {
                            closeQuietly(socket)
                            continue
                        }
                        clientSocket = socket
                        lastPong = System.currentTimeMillis()
                        startIo(socket, gen)
                        enqueue("WELCOME|OK|GUEST", gen)
                        main.post { if (current(gen)) listener.onConnected(NetRole.HOST) }
                    } catch (e: Exception) {
                        if (!active(gen)) break
                        sleepQuietly(80L)
                    }
                }
            }
        }
    }

    fun join(host: HostInfo, nick: String) {
        stop()
        disconnecting.set(false)
        val gen = generation.get()
        if (!isUsableIp(host.ip)) {
            val text = "房间地址无效（${host.ip}），请重新搜索；若仍失败，让房主改用热点"
            main.post { if (current(gen)) listener.onStatus(text) }
            return
        }
        if (host.port !in 1..65535) {
            val text = "房间端口无效（${host.port}），请重新搜索"
            main.post { if (current(gen)) listener.onStatus(text) }
            return
        }
        running.set(true)
        myNick = nick
        role = NetRole.GUEST
        main.post { if (current(gen)) listener.onStatus("正在连接…") }

        // 关键：connect 是阻塞网络调用，必须放在工作线程，否则主线程会抛 NetworkOnMainThreadException
        spawn("drw-connect", gen) {
            val socket = try {
                Socket().apply {
                    connect(InetSocketAddress(host.ip, host.port), 5000)
                    tcpNoDelay = true
                }
            } catch (e: Exception) {
                if (current(gen)) {
                    main.post {
                        if (current(gen)) {
                            listener.onStatus("连接失败：${describe(e)}")
                            // 失败后自动恢复搜索，方便直接重试
                            main.postDelayed({
                                if (current(gen) && !running.get()) startDiscover(myNick)
                            }, 900L)
                        }
                    }
                }
                return@spawn
            }
            if (!active(gen)) {
                closeQuietly(socket)
                return@spawn
            }
            clientSocket = socket
            lastPong = System.currentTimeMillis()
            startIo(socket, gen)
            enqueue("HELLO|$nick", gen)
            main.post { if (current(gen)) listener.onConnected(NetRole.GUEST) }
        }
    }

    fun sendState(json: JSONObject) {
        enqueue("STATE|${json.toString()}", generation.get())
    }

    fun sendAction(action: String, value: String = "") {
        enqueue("ACT|$action|$value", generation.get())
    }

    fun stop() {
        generation.incrementAndGet()
        running.set(false)
        closeQuietly(serverSocket)
        closeQuietly(udpSocket)
        closeQuietly(clientSocket)
        serverSocket = null
        udpSocket = null
        clientSocket = null
        writeQueue.clear()
        synchronized(hosts) { hosts.clear() }
        role = NetRole.NONE
        roomCode = ""
        hostTcpPort = NetConfig.TCP_PORT
    }
    // endregion

    // region UDP 发现（全部在工作线程）
    private fun setupUdpForHost(gen: Int) {
        val socket = try {
            DatagramSocket(NetConfig.UDP_PORT).apply {
                reuseAddress = true
                broadcast = true
            }
        } catch (e: Exception) {
            if (current(gen)) {
                val text = "广播不可用（${describe(e)}），房间仍可创建；对手若搜不到请换热点"
                main.post { if (current(gen)) listener.onStatus(text) }
            }
            return
        }
        if (!active(gen)) {
            closeQuietly(socket)
            return
        }
        udpSocket = socket
        spawn("drw-adv", gen) {
            while (active(gen) && !socket.isClosed) {
                advertiseOnce(gen)
                sleepQuietly(900L)
            }
        }
        spawn("drw-query", gen) {
            val buf = ByteArray(128)
            while (active(gen) && !socket.isClosed) {
                try {
                    val packet = DatagramPacket(buf, buf.size)
                    socket.receive(packet)
                    val msg = String(packet.data, 0, packet.length, StandardCharsets.UTF_8)
                    if (msg == "${NetConfig.MAGIC}|QUERY") advertiseOnce(gen)
                } catch (e: Exception) {
                    if (!active(gen)) break
                    sleepQuietly(80L)
                }
            }
        }
    }

    private fun advertiseOnce(gen: Int) {
        if (!active(gen) || role != NetRole.HOST) return
        val msg = "${NetConfig.MAGIC}|ADV|$roomCode|${localIp()}|$hostTcpPort|$myNick"
        sendUdp(msg, gen)
    }

    private fun sendUdp(msg: String, gen: Int) {
        val socket = udpSocket ?: return
        val data = msg.toByteArray(Charsets.UTF_8)
        for (address in broadcastAddresses()) {
            if (!active(gen)) break
            try {
                socket.send(DatagramPacket(data, data.size, InetAddress.getByName(address), NetConfig.UDP_PORT))
            } catch (_: Exception) {
                // 某些 ROM 拒绝受限广播，其他地址仍会尝试
            }
        }
    }

    private fun publishHosts(gen: Int) {
        val snapshot = synchronized(hosts) {
            val now = System.currentTimeMillis()
            val it = hosts.values.iterator()
            while (it.hasNext()) {
                if (now - it.next().seenMs > 2600L) it.remove()
            }
            hosts.values.sortedBy { it.ip }.take(4)
        }
        main.post { if (current(gen)) listener.onHosts(snapshot) }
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

    private fun isUsableIp(ip: String?): Boolean {
        if (ip.isNullOrBlank() || ip.contains(":")) return false
        if (ip == "0.0.0.0" || ip.startsWith("127.") || ip.startsWith("169.254.")) return false
        return ipToInt(ip) != 0
    }

    /** 异常信息可能为空（例如 NetworkOnMainThreadException），统一转成可操作的中文提示。 */
    private fun describe(e: Exception): String {
        val raw = e.message?.takeIf { it.isNotBlank() }
        return when (e) {
            is NetworkOnMainThreadException -> "网络操作被系统拦截（主线程）。请升级到 v0.1.3d，本版本已把连接移到后台线程"
            is SocketTimeoutException -> "连接超时 5 秒。确认两台设备在同一 Wi-Fi / 热点，且房主房间还在"
            is ConnectException -> "连接被拒绝或网络不可达。确认房主已创建房间；可重试或改用热点"
            is UnknownHostException -> "房间 IP 无效（${raw ?: "未知地址"}），请重新搜索"
            is BindException -> "端口被占用（${raw ?: "无可用端口"}），请关闭其他联机应用后重试"
            is SecurityException -> "系统拒绝了网络访问，请检查应用权限"
            else -> "${e.javaClass.simpleName}${if (raw != null) "：$raw" else "（无详细信息）"}"
        }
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

    private fun closeQuietly(socket: java.io.Closeable?) {
        try { socket?.close() } catch (_: Exception) {}
    }

    private fun sleepQuietly(ms: Long) {
        try { Thread.sleep(ms) } catch (_: InterruptedException) {}
    }
    // endregion

    // region TCP I/O（全部在工作线程）
    private fun startIo(socket: Socket, gen: Int) {
        val reader = try {
            BufferedReader(InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))
        } catch (e: Exception) {
            if (current(gen)) {
                val text = "读取通道失败：${describe(e)}"
                main.post { if (current(gen)) listener.onStatus(text) }
            }
            return
        }
        spawn("drw-read", gen) {
            try {
                while (active(gen) && !socket.isClosed) {
                    val line = reader.readLine() ?: break
                    handleLine(line, gen)
                }
            } catch (e: Exception) {
                if (active(gen)) {
                    val text = "连接异常：${describe(e)}"
                    main.post { if (current(gen)) listener.onStatus(text) }
                }
            } finally {
                if (current(gen)) main.post { notifyDisconnected("对手已断开", gen) }
            }
        }
        spawn("drw-write", gen) {
            val writer = try {
                java.io.PrintWriter(OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true)
            } catch (e: Exception) {
                if (current(gen)) {
                    val text = "写入通道失败：${describe(e)}"
                    main.post { if (current(gen)) listener.onStatus(text) }
                }
                return@spawn
            }
            while (active(gen) && !socket.isClosed) {
                val line = writeQueue.poll(200L, TimeUnit.MILLISECONDS) ?: continue
                try {
                    writer.println(line)
                    if (writer.checkError()) break
                } catch (_: Exception) { break }
            }
        }
        spawn("drw-ping", gen) {
            while (active(gen) && !socket.isClosed) {
                sleepQuietly(2000L)
                if (!active(gen)) break
                enqueue("PING", gen)
                if (System.currentTimeMillis() - lastPong > 7000L) {
                    notifyDisconnected("连接超时", gen)
                    break
                }
            }
        }
    }

    private fun handleLine(line: String, gen: Int) {
        when {
            line.startsWith("HELLO|") -> {
                peerNick = line.removePrefix("HELLO|")
                val nick = peerNick
                main.post { if (current(gen)) listener.onStatus("对手 $nick 已加入") }
            }
            line.startsWith("WELCOME|") -> {
                main.post { if (current(gen)) listener.onStatus("已连接到房主") }
            }
            line.startsWith("ACT|") -> {
                if (role == NetRole.HOST) {
                    val parts = line.split("|", limit = 3)
                    val action = parts.getOrNull(1) ?: return
                    val value = parts.getOrNull(2) ?: ""
                    main.post { if (current(gen)) listener.onRemoteAction(action, value) }
                }
            }
            line.startsWith("STATE|") -> {
                if (role == NetRole.GUEST) {
                    try {
                        val json = JSONObject(line.substring(6))
                        main.post { if (current(gen)) listener.onState(json) }
                    } catch (_: Exception) {}
                }
            }
            line == "PING" -> enqueue("PONG", gen)
            line == "PONG" -> lastPong = System.currentTimeMillis()
            line == "BYE" -> notifyDisconnected("对手退出房间", gen)
        }
    }

    private fun notifyDisconnected(reason: String, gen: Int) {
        if (!current(gen) || !disconnecting.compareAndSet(false, true)) return
        val wasConnected = role != NetRole.NONE
        stop()
        if (wasConnected) main.post { listener.onDisconnected(reason) }
    }

    private fun enqueue(line: String, gen: Int) {
        if (active(gen)) writeQueue.offer(line)
    }

    private fun spawn(name: String, gen: Int, block: () -> Unit) {
        val t = Thread({
            try { block() } catch (e: Exception) {
                if (current(gen)) {
                    val text = "网络线程异常：${describe(e)}"
                    main.post { if (current(gen)) listener.onStatus(text) }
                }
            }
        }, name)
        t.isDaemon = true
        threads.add(t)
        t.start()
    }
    // endregion
}
