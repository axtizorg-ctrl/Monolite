package com.example.blocker

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.BlockedDomainEntity
import com.example.data.CycleResetHelper
import com.example.data.DomainMatcher
import com.example.data.MonoliteClock
import com.example.data.MonoliteDatabase
import com.example.data.PomodoroCompletionCoordinator
import com.example.data.PomodoroTimerStore
import com.example.data.ScreenAllowanceStore
import com.example.data.SystemMonoliteClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

data class VpnBlockerStatus(
    val isRunning: Boolean = false,
    val isPrivateDnsActive: Boolean = false,
    val privateDnsServerName: String? = null,
    val blockedAttemptsToday: Int = 0,
    val lastBlockedDomain: String? = null,
    val wasRevokedBySystem: Boolean = false
)

class MonoliteDnsVpnService : VpnService() {

    private val clock: MonoliteClock = SystemMonoliteClock
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val vpnControlExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "monolite-vpn-control").apply { isDaemon = true }
    }
    private val vpnControlDispatcher = vpnControlExecutor.asCoroutineDispatcher()
    internal val dnsExecutor = createBoundedDnsExecutor()
    private val tunGeneration = AtomicInteger(0)
    private val writeLock = Any()
    private val statsLock = Any()

    private data class TcpFlowKey(
        val isIpv6: Boolean,
        val srcHost: String,
        val srcPort: Int,
        val dstPort: Int
    )

    internal class TcpDnsSession(
        var clientNextSeq: Long,
        var serverSeq: Long,
        val requestBuffer: ByteArrayOutputStream = ByteArrayOutputStream(),
        @Volatile var lastTouchedElapsedMs: Long = 0L,
        @Volatile var completed: Boolean = false
    )

    private val tcpSessions = ConcurrentHashMap<TcpFlowKey, TcpDnsSession>()

    @Volatile
    private var tunInterface: ParcelFileDescriptor? = null

    @Volatile
    private var isForegroundPromoted: Boolean = false

    @Volatile
    private var blockedRules: List<BlockedDomainEntity> = emptyList()

    @Volatile
    private var upstreamDnsServers: List<InetAddress> = defaultUpstreamServers()

    @Volatile
    private var lastShieldLaunchAtMs: Long = Long.MIN_VALUE

    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var tickerJob: Job? = null
    private var currentStatsDayKey: String = CycleResetHelper.currentDayKey()

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        ensureNotificationChannel(this)
        observeBlockedDomains()
        registerNetworkMonitor()
        registerPassExpiryListener()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val startedInForeground = intent?.getBooleanExtra(EXTRA_STARTED_IN_FOREGROUND, false) == true
        if (startedInForeground && !isForegroundPromoted) {
            promoteToForeground()
        }

        when (intent?.action) {
            ACTION_STOP -> {
                stopVpnInternal(revoked = false)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_LOCK_NOW -> {
                serviceScope.launch(vpnControlDispatcher) {
                    ScreenAllowanceStore.getInstance(this@MonoliteDnsVpnService).returnActivePassToBank()
                    refreshOngoingNotification()
                }
                return START_STICKY
            }
            ACTION_REFRESH_RULES -> {
                scheduleReestablish()
                return START_STICKY
            }
        }

        if (prepare(this) != null) {
            _status.update { it.copy(isRunning = false) }
            stopVpnInternal(revoked = false)
            stopSelf()
            return START_NOT_STICKY
        }

        if (!isForegroundPromoted) {
            promoteToForeground()
        }
        scheduleReestablish()
        startSharedWebsiteSessionTicker()
        return START_STICKY
    }

    override fun onRevoke() {
        stopVpnInternal(revoked = true)
        stopSelf()
        super.onRevoke()
    }

    override fun onDestroy() {
        if (activeInstance === this) {
            activeInstance = null
        }
        ScreenAllowanceStore.getInstance(this).setOnPassBecameLockedListener(null)
        tickerJob?.cancel()
        tickerJob = null
        serviceScope.cancel()
        tunGeneration.incrementAndGet()
        closeTunInterface()
        unregisterNetworkMonitor()
        tcpSessions.clear()
        runCatching { dnsExecutor.shutdownNow() }
        runCatching { vpnControlDispatcher.close() }
        runCatching { vpnControlExecutor.shutdownNow() }
        isForegroundPromoted = false
        _status.update { it.copy(isRunning = false) }
        super.onDestroy()
    }

    private fun promoteToForeground() {
        val notification = buildOngoingNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            @Suppress("DEPRECATION")
            startForeground(NOTIFICATION_ID, notification)
        }
        isForegroundPromoted = true
    }

    private fun observeBlockedDomains() {
        val dao = MonoliteDatabase.getInstance(this).monoliteDao()
        serviceScope.launch {
            dao.observeBlockedDomains().collect { rules ->
                blockedRules = rules
                if (tunInterface != null) {
                    refreshOngoingNotification()
                }
            }
        }
    }

    private fun registerPassExpiryListener() {
        val allowance = ScreenAllowanceStore.getInstance(this)
        allowance.setOnPassBecameLockedListener {
            serviceScope.launch(vpnControlDispatcher) {
                reestablishTunInterfaceInternal()
                val recentDomain = allowance.getRecentBlockedWebsiteDomain(windowMs = 120_000L)
                if (recentDomain != null &&
                    MonoliteBlockerService.isForegroundAppBrowser() &&
                    isDeviceAwakeAndUnlocked()
                ) {
                    val matched = DomainMatcher.findMatchingRule(recentDomain, blockedRules)
                    if (matched != null) {
                        launchWebsiteShieldIfAppropriate(matched.domain)
                    }
                }
                allowance.clearRecentBlockedWebsiteActivity()
                refreshOngoingNotification()
            }
        }
    }

    private fun scheduleReestablish() {
        serviceScope.launch(vpnControlDispatcher) {
            reestablishTunInterfaceInternal()
        }
    }

    private fun requestStopAsync() {
        serviceScope.launch(vpnControlDispatcher) {
            stopVpnInternal(revoked = false)
            stopSelf()
        }
    }

    @Synchronized
    private fun reestablishTunInterfaceInternal() {
        if (prepare(this) != null) return

        val builder = Builder()
            .setSession("Monolite Website Blocker")
            .setMtu(1500)
            .addAddress(TUN_IPV4_CLIENT, 32)
            .addRoute(TUN_IPV4_DNS, 32)
            .addDnsServer(TUN_IPV4_DNS)
            .addAddress(TUN_IPV6_CLIENT, 128)
            .addRoute(TUN_IPV6_DNS, 128)
            .addDnsServer(TUN_IPV6_DNS)
            .setBlocking(true)
            .allowBypass()

        runCatching { builder.addDisallowedApplication(packageName) }

        // M3: Establish the new TUN BEFORE closing the existing interface so a transient failure
        // or rebuild never leaves a traffic-leaking gap.
        val oldTun = tunInterface
        val newTun = runCatching { builder.establish() }.getOrNull()
        if (newTun == null) {
            if (oldTun == null) {
                _status.update { it.copy(isRunning = false) }
            }
            return
        }

        val nextGen = tunGeneration.incrementAndGet()
        tcpSessions.clear()
        tunInterface = newTun
        runCatching { oldTun?.close() }

        _status.update {
            it.copy(
                isRunning = true,
                wasRevokedBySystem = false
            )
        }
        detectCurrentNetworkDnsState()
        refreshOngoingNotification()

        Thread({
            runTunPacketLoop(newTun, nextGen)
        }, "monolite-dns-tun-$nextGen").apply {
            isDaemon = true
            start()
        }
    }

    private fun runTunPacketLoop(pfd: ParcelFileDescriptor, generation: Int) {
        val input = FileInputStream(pfd.fileDescriptor)
        val output = FileOutputStream(pfd.fileDescriptor)
        val buffer = ByteArray(4096)

        while (tunGeneration.get() == generation && tunInterface === pfd) {
            val readLen = try {
                input.read(buffer)
            } catch (_: Exception) {
                break
            }
            if (readLen <= 0) {
                if (readLen < 0) break
                continue
            }

            val packetCopy = buffer.copyOf(readLen)
            val parsedUdp = DnsPacketCodec.parseIpUdpDnsPacket(packetCopy, readLen)
            if (parsedUdp != null) {
                runCatching {
                    dnsExecutor.execute {
                        handleUdpDnsPacket(parsedUdp, output, generation, pfd)
                    }
                }
                continue
            }

            val parsedTcp = DnsPacketCodec.parseIpTcpDnsPacket(packetCopy, readLen)
            if (parsedTcp != null) {
                runCatching {
                    dnsExecutor.execute {
                        handleTcpDnsPacket(parsedTcp, output, generation, pfd)
                    }
                }
            }
        }
    }

    private fun handleUdpDnsPacket(
        request: ParsedDnsPacket,
        output: FileOutputStream,
        generation: Int,
        pfd: ParcelFileDescriptor
    ) {
        if (tunGeneration.get() != generation || tunInterface !== pfd) return

        val responsePayload = resolveDnsQueryPayload(
            dnsPayload = request.dnsPayload,
            question = DnsPacketCodec.DnsQuestion(
                transactionId = request.transactionId,
                flags = request.flags,
                qName = request.queryDomain,
                qType = request.qType,
                qClass = request.qClass,
                questionEndOffset = request.questionEndOffset
            ),
            preferTcpUpstream = false
        ) ?: return

        val responsePacket = DnsPacketCodec.buildUdpResponsePacket(request, responsePayload)
        writePacketToTun(output, responsePacket, generation, pfd)
    }

    private fun handleTcpDnsPacket(
        packet: ParsedTcpPacket,
        output: FileOutputStream,
        generation: Int,
        pfd: ParcelFileDescriptor
    ) {
        if (tunGeneration.get() != generation || tunInterface !== pfd) return

        evictStaleTcpSessions()
        val srcHost = runCatching { InetAddress.getByAddress(packet.srcAddress).hostAddress ?: "" }
            .getOrDefault("")
        val key = TcpFlowKey(
            isIpv6 = packet.isIpv6,
            srcHost = srcHost,
            srcPort = packet.srcPort,
            dstPort = packet.dstPort
        )

        if (packet.isRst) {
            tcpSessions.remove(key)
            return
        }

        val now = clock.elapsedRealtimeMillis()
        if (packet.isSyn && !packet.isAck) {
            val initialServerSeq = (System.nanoTime() and 0x7FFFFFFFL)
            val clientNext = (packet.seqNumber + 1L) and 0xFFFFFFFFL
            val session = TcpDnsSession(
                clientNextSeq = clientNext,
                serverSeq = (initialServerSeq + 1L) and 0xFFFFFFFFL,
                lastTouchedElapsedMs = now
            )
            tcpSessions[key] = session
            val synAck = DnsPacketCodec.buildTcpResponsePacket(
                request = packet,
                seqNumber = initialServerSeq,
                ackNumber = clientNext,
                flags = DnsPacketCodec.TCP_FLAG_SYN or DnsPacketCodec.TCP_FLAG_ACK
            )
            writePacketToTun(output, synAck, generation, pfd)
            return
        }

        val session = tcpSessions[key]
        if (session == null) {
            val rst = DnsPacketCodec.buildTcpResponsePacket(
                request = packet,
                seqNumber = packet.ackNumber and 0xFFFFFFFFL,
                ackNumber = (packet.seqNumber + packet.payload.size.toLong().coerceAtLeast(1L)) and 0xFFFFFFFFL,
                flags = DnsPacketCodec.TCP_FLAG_RST or DnsPacketCodec.TCP_FLAG_ACK
            )
            writePacketToTun(output, rst, generation, pfd)
            return
        }

        var dnsRequestPayload: ByteArray? = null
        synchronized(session) {
            session.lastTouchedElapsedMs = now
            if (session.completed) return

            if (packet.payload.isNotEmpty()) {
                if (packet.seqNumber == session.clientNextSeq &&
                    session.requestBuffer.size() + packet.payload.size <= 4098
                ) {
                    session.requestBuffer.write(packet.payload)
                    session.clientNextSeq = (session.clientNextSeq + packet.payload.size.toLong()) and 0xFFFFFFFFL

                    val ack = DnsPacketCodec.buildTcpResponsePacket(
                        request = packet,
                        seqNumber = session.serverSeq,
                        ackNumber = session.clientNextSeq,
                        flags = DnsPacketCodec.TCP_FLAG_ACK
                    )
                    writePacketToTun(output, ack, generation, pfd)

                    val accumulated = session.requestBuffer.toByteArray()
                    if (accumulated.size >= 2) {
                        val declaredLen = DnsPacketCodec.readUInt16(accumulated, 0)
                        if (declaredLen in 12..4096 && accumulated.size >= 2 + declaredLen) {
                            dnsRequestPayload = accumulated.copyOfRange(2, 2 + declaredLen)
                            session.completed = true
                        }
                    }
                } else {
                    tcpSessions.remove(key)
                    val rst = DnsPacketCodec.buildTcpResponsePacket(
                        request = packet,
                        seqNumber = session.serverSeq,
                        ackNumber = session.clientNextSeq,
                        flags = DnsPacketCodec.TCP_FLAG_RST or DnsPacketCodec.TCP_FLAG_ACK
                    )
                    writePacketToTun(output, rst, generation, pfd)
                    return
                }
            }

            if (packet.isFin && dnsRequestPayload == null) {
                session.clientNextSeq = (session.clientNextSeq + 1L) and 0xFFFFFFFFL
                val finAck = DnsPacketCodec.buildTcpResponsePacket(
                    request = packet,
                    seqNumber = session.serverSeq,
                    ackNumber = session.clientNextSeq,
                    flags = DnsPacketCodec.TCP_FLAG_FIN or DnsPacketCodec.TCP_FLAG_ACK
                )
                tcpSessions.remove(key)
                writePacketToTun(output, finAck, generation, pfd)
                return
            }
        }

        val queryBytes = dnsRequestPayload ?: return
        val parsedQuestion = DnsPacketCodec.parseDnsQuery(queryBytes)
        if (parsedQuestion == null) {
            tcpSessions.remove(key)
            val rst = DnsPacketCodec.buildTcpResponsePacket(
                request = packet,
                seqNumber = session.serverSeq,
                ackNumber = session.clientNextSeq,
                flags = DnsPacketCodec.TCP_FLAG_RST or DnsPacketCodec.TCP_FLAG_ACK
            )
            writePacketToTun(output, rst, generation, pfd)
            return
        }

        val responseDns = resolveDnsQueryPayload(
            dnsPayload = queryBytes,
            question = parsedQuestion,
            preferTcpUpstream = true
        )
        if (responseDns == null) {
            tcpSessions.remove(key)
            val rst = DnsPacketCodec.buildTcpResponsePacket(
                request = packet,
                seqNumber = session.serverSeq,
                ackNumber = session.clientNextSeq,
                flags = DnsPacketCodec.TCP_FLAG_RST or DnsPacketCodec.TCP_FLAG_ACK
            )
            writePacketToTun(output, rst, generation, pfd)
            return
        }

        val framed = ByteArray(2 + responseDns.size)
        framed[0] = ((responseDns.size ushr 8) and 0xFF).toByte()
        framed[1] = (responseDns.size and 0xFF).toByte()
        System.arraycopy(responseDns, 0, framed, 2, responseDns.size)

        synchronized(session) {
            val dataPacket = DnsPacketCodec.buildTcpResponsePacket(
                request = packet,
                seqNumber = session.serverSeq,
                ackNumber = session.clientNextSeq,
                flags = DnsPacketCodec.TCP_FLAG_PSH or DnsPacketCodec.TCP_FLAG_ACK or DnsPacketCodec.TCP_FLAG_FIN,
                payload = framed
            )
            writePacketToTun(output, dataPacket, generation, pfd)
            tcpSessions.remove(key)
        }
    }

    private fun evictStaleTcpSessions() {
        val now = clock.elapsedRealtimeMillis()
        evictStaleTcpSessionsFromMap(tcpSessions, now)
    }

    private fun resolveDnsQueryPayload(
        dnsPayload: ByteArray,
        question: DnsPacketCodec.DnsQuestion,
        preferTcpUpstream: Boolean
    ): ByteArray? {
        val allowance = ScreenAllowanceStore.getInstance(this)
        val timerStore = PomodoroTimerStore.getInstance(this)
        if (timerStore.readSnapshot().hasExpiredJustNow) {
            runBlocking {
                PomodoroCompletionCoordinator.completeExpiredIfNeeded(this@MonoliteDnsVpnService)
            }
        }

        val matchingRule = DomainMatcher.findMatchingRule(question.qName, blockedRules)
        if (matchingRule != null) {
            allowance.refreshState()
            val unlocked = allowance.canOpenBlockedAppNow()
            if (!unlocked) {
                val questionSection = dnsPayload.copyOfRange(12, question.questionEndOffset)
                val blockedPayload = DnsPacketCodec.buildBlockedDnsPayload(
                    transactionId = question.transactionId,
                    flags = question.flags,
                    qType = question.qType,
                    qClass = question.qClass,
                    questionSection = questionSection,
                    ttlSeconds = 1L
                )

                if (question.qType == DnsPacketCodec.QTYPE_A || question.qType == DnsPacketCodec.QTYPE_AAAA) {
                    recordBlockedAttempt(matchingRule.domain)
                    if (isDeviceAwakeAndUnlocked() && MonoliteBlockerService.isForegroundAppBrowser()) {
                        launchWebsiteShieldIfAppropriate(matchingRule.domain)
                    }
                }
                return blockedPayload
            } else {
                // Only record foreground browser access & break forfeiture when user is genuinely
                // awake and browsing in a browser, preventing background/screen-off DNS prefetches
                // from stealing Pomodoro rest bonuses.
                if (isDeviceAwakeAndUnlocked() && MonoliteBlockerService.isForegroundAppBrowser()) {
                    allowance.recordBlockedWebsiteAccess(matchingRule.domain)
                }
            }
        }

        val upstreamPayload = if (preferTcpUpstream) {
            forwardDnsQueryToUpstreamTcp(dnsPayload) ?: forwardDnsQueryToUpstream(dnsPayload)
        } else {
            forwardDnsQueryToUpstream(dnsPayload)
        } ?: return null

        return if (matchingRule != null) {
            DnsPacketCodec.clampAnswerTtls(upstreamPayload, maxTtlSeconds = 1L)
        } else {
            upstreamPayload
        }
    }

    private fun writePacketToTun(
        output: FileOutputStream,
        packet: ByteArray,
        generation: Int,
        pfd: ParcelFileDescriptor
    ) {
        synchronized(writeLock) {
            if (tunGeneration.get() != generation || tunInterface !== pfd) return
            runCatching { output.write(packet) }
        }
    }

    private fun forwardDnsQueryToUpstream(dnsPayload: ByteArray): ByteArray? {
        val candidates = (upstreamDnsServers + defaultUpstreamServers()).distinct()
        val responseBuf = ByteArray(4096)

        for (server in candidates) {
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket()
                if (!protect(socket)) {
                    socket.close()
                    continue
                }
                socket.soTimeout = 2_000
                val outPacket = DatagramPacket(dnsPayload, dnsPayload.size, server, 53)
                socket.send(outPacket)

                val inPacket = DatagramPacket(responseBuf, responseBuf.size)
                socket.receive(inPacket)
                return responseBuf.copyOf(inPacket.length)
            } catch (_: Exception) {
                // Try next upstream resolver
            } finally {
                runCatching { socket?.close() }
            }
        }
        return null
    }

    private fun forwardDnsQueryToUpstreamTcp(dnsPayload: ByteArray): ByteArray? {
        val candidates = (upstreamDnsServers + defaultUpstreamServers()).distinct()
        for (server in candidates) {
            var socket: Socket? = null
            try {
                socket = Socket()
                if (!protect(socket)) {
                    socket.close()
                    continue
                }
                socket.soTimeout = 2_500
                socket.connect(InetSocketAddress(server, 53), 2_000)
                val out = DataOutputStream(socket.getOutputStream())
                out.writeShort(dnsPayload.size)
                out.write(dnsPayload)
                out.flush()

                val input = DataInputStream(socket.getInputStream())
                val respLen = input.readUnsignedShort()
                if (respLen in 12..16384) {
                    val resp = ByteArray(respLen)
                    input.readFully(resp)
                    return resp
                }
            } catch (_: Exception) {
                // Try next upstream resolver
            } finally {
                runCatching { socket?.close() }
            }
        }
        return null
    }

    private fun recordBlockedAttempt(domain: String) {
        val today = CycleResetHelper.currentDayKey(clock.nowMillis())
        synchronized(statsLock) {
            if (today != currentStatsDayKey) {
                currentStatsDayKey = today
                _status.update {
                    it.copy(
                        blockedAttemptsToday = 1,
                        lastBlockedDomain = domain
                    )
                }
            } else {
                _status.update {
                    it.copy(
                        blockedAttemptsToday = it.blockedAttemptsToday + 1,
                        lastBlockedDomain = domain
                    )
                }
            }
        }
    }

    private fun startSharedWebsiteSessionTicker() {
        tickerJob?.cancel()
        tickerJob = serviceScope.launch {
            var tickCount = 0
            while (isActive) {
                delay(1_000L)
                tickCount++
                if (tickCount % 10 == 0) {
                    evictStaleTcpSessions()
                }
                if (tunInterface == null) continue
                if (!isDeviceAwakeAndUnlocked()) continue

                val timerStore = PomodoroTimerStore.getInstance(this@MonoliteDnsVpnService)
                if (timerStore.readSnapshot().hasExpiredJustNow) {
                    PomodoroCompletionCoordinator.completeExpiredIfNeeded(this@MonoliteDnsVpnService)
                }

                val allowance = ScreenAllowanceStore.getInstance(this@MonoliteDnsVpnService)
                allowance.refreshState()
                if (allowance.canOpenBlockedAppNow() &&
                    MonoliteBlockerService.isAccessibilityActive() &&
                    MonoliteBlockerService.isForegroundAppBrowser() &&
                    allowance.getActiveWebsiteBrowserSessionDomain() != null
                ) {
                    if (timerStore.readSnapshot().uiState.let { it.isBreakPhase && it.isRunning }) {
                        timerStore.markBlockedAppUsedDuringBreak()
                    }
                    allowance.consumeSharedScreenSecondIfNeeded()
                }
            }
        }
    }

    private fun launchWebsiteShieldIfAppropriate(domain: String) {
        val now = clock.elapsedRealtimeMillis()
        if (now - lastShieldLaunchAtMs < 4_000L) return
        lastShieldLaunchAtMs = now

        val intent = Intent(this, BlockShieldActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION
            )
            putExtra(BlockShieldActivity.EXTRA_BLOCKED_APP_NAME, domain)
            putExtra(BlockShieldActivity.EXTRA_BLOCKED_PACKAGE, domain)
            putExtra(BlockShieldActivity.EXTRA_IS_WEBSITE, true)
        }

        // M6: Prefer the active AccessibilityService context when available (exempt from BAL).
        val launchedViaA11y = MonoliteBlockerService.launchWebsiteShieldFromAccessibility(domain)
        if (launchedViaA11y) return

        // On Android 10+ background VpnService startActivity() may be suppressed by BAL restrictions,
        // so also post a high-priority heads-up / full-screen-intent alert notification as reliable fallback.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val started = runCatching { startActivity(intent) }.isSuccess
            if (started) return
        }
        postWebsiteBlockedNotification(domain, intent)
    }

    private fun postWebsiteBlockedNotification(domain: String, shieldIntent: Intent) {
        ensureShieldAlertChannel(this)
        val piFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val contentPi = PendingIntent.getActivity(this, SHIELD_ALERT_NOTIFICATION_ID, shieldIntent, piFlags)
        val notification = NotificationCompat.Builder(this, SHIELD_ALERT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_monolite)
            .setContentTitle("$domain is blocked")
            .setContentText("Tap to open Monolite Shield or spend Screentime Bank time.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(contentPi)
            .setFullScreenIntent(contentPi, true)
            .build()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching { nm.notify(SHIELD_ALERT_NOTIFICATION_ID, notification) }
    }

    private fun registerNetworkMonitor() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        detectCurrentNetworkDnsState()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                updateDnsStateFromLinkProperties(cm, network, linkProperties)
            }

            override fun onAvailable(network: Network) {
                detectCurrentNetworkDnsState()
            }

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                detectCurrentNetworkDnsState()
            }
        }
        networkCallback = cb
        runCatching { cm.registerDefaultNetworkCallback(cb) }
    }

    private fun unregisterNetworkMonitor() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val cb = networkCallback ?: return
        runCatching { cm.unregisterNetworkCallback(cb) }
        networkCallback = null
    }

    private fun detectCurrentNetworkDnsState() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val underlying = findUnderlyingNonVpnNetwork(cm) ?: return
        val lp = cm.getLinkProperties(underlying) ?: return
        updateDnsStateFromLinkProperties(cm, underlying, lp)
    }

    private fun updateDnsStateFromLinkProperties(
        cm: ConnectivityManager,
        network: Network,
        linkProperties: LinkProperties
    ) {
        // M5: Ignore our own (or any) VPN transport LinkProperties for both upstream DNS and Private DNS.
        val caps = cm.getNetworkCapabilities(network)
        val isVpnTransport = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        if (isVpnTransport) {
            return
        }

        val nonTunServers = linkProperties.dnsServers
            .filter { addr ->
                !addr.isLoopbackAddress &&
                    !addr.isAnyLocalAddress &&
                    !addr.address.contentEquals(tunIpv4DnsBytes) &&
                    !addr.address.contentEquals(tunIpv6DnsBytes)
            }
            .sortedBy { if (it is Inet4Address) 0 else 1 }
        if (nonTunServers.isNotEmpty()) {
            upstreamDnsServers = nonTunServers
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val privateActive = linkProperties.isPrivateDnsActive
            val serverName = linkProperties.privateDnsServerName
            _status.update {
                it.copy(
                    isPrivateDnsActive = privateActive,
                    privateDnsServerName = serverName
                )
            }
            refreshOngoingNotification()
        }
    }

    private fun stopVpnInternal(revoked: Boolean) {
        tunGeneration.incrementAndGet()
        tcpSessions.clear()
        closeTunInterface()
        _status.update {
            it.copy(
                isRunning = false,
                wasRevokedBySystem = revoked
            )
        }
        isForegroundPromoted = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    }

    @Synchronized
    private fun closeTunInterface() {
        runCatching { tunInterface?.close() }
        tunInterface = null
    }

    private fun isDeviceAwakeAndUnlocked(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        val isInteractive = pm?.isInteractive ?: true
        if (!isInteractive) return false
        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        return km?.isKeyguardLocked != true
    }

    private fun refreshOngoingNotification() {
        if (tunInterface == null) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching { nm.notify(NOTIFICATION_ID, buildOngoingNotification()) }
    }

    private fun buildOngoingNotification(): Notification {
        val enabledCount = blockedRules.count { it.isEnabled }
        val allowance = ScreenAllowanceStore.getInstance(this).readSnapshot()
        val currentStatus = _status.value
        val a11yActive = MonoliteBlockerService.isAccessibilityActive()
        val piFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }

        val openFocusIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(BlockShieldActivity.EXTRA_OPEN_FOCUS, true)
        }
        val openPending = PendingIntent.getActivity(this, 701, openFocusIntent, piFlags)

        val stopIntent = Intent(this, MonoliteDnsVpnService::class.java).apply {
            action = ACTION_STOP
            putExtra(EXTRA_STARTED_IN_FOREGROUND, Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
        }
        val stopPending = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(this, 702, stopIntent, piFlags)
        } else {
            PendingIntent.getService(this, 702, stopIntent, piFlags)
        }

        val lockNowIntent = Intent(this, MonoliteDnsVpnService::class.java).apply {
            action = ACTION_LOCK_NOW
            putExtra(EXTRA_STARTED_IN_FOREGROUND, Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
        }
        val lockPending = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(this, 703, lockNowIntent, piFlags)
        } else {
            PendingIntent.getService(this, 703, lockNowIntent, piFlags)
        }

        val statusLine = when {
            currentStatus.isPrivateDnsActive -> "Bypassed by Private DNS • Turn Private DNS Off"
            !a11yActive -> "DNS only • Enable Accessibility for timed browser tracking"
            allowance.isFocusSessionActive -> "Focus active • $enabledCount sites strictly locked"
            allowance.remainingUnlockSeconds > 0L -> "Unlocked pass running • $enabledCount sites watched"
            else -> "Shield active • $enabledCount blocked websites"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_monolite)
            .setContentTitle("Monolite Website Shield")
            .setContentText(statusLine)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openPending)
            .addAction(0, "Pause VPN", stopPending)
            .apply {
                if (allowance.remainingUnlockSeconds > 0L) {
                    addAction(0, "Lock Now", lockPending)
                }
            }
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "monolite_website_blocker_v1"
        private const val NOTIFICATION_ID = 4208
        private const val SHIELD_ALERT_CHANNEL_ID = "monolite_website_shield_alert_v1"
        private const val SHIELD_ALERT_NOTIFICATION_ID = 4209
        internal const val DNS_CORE_THREADS = 4
        internal const val DNS_MAX_THREADS = 8
        internal const val DNS_QUEUE_CAPACITY = 64
        internal const val MAX_TCP_SESSIONS = 256
        internal const val TCP_SESSION_IDLE_TIMEOUT_MS = 10_000L

        internal fun <K> evictStaleTcpSessionsFromMap(
            sessions: MutableMap<K, TcpDnsSession>,
            nowElapsedMs: Long,
            idleTimeoutMs: Long = TCP_SESSION_IDLE_TIMEOUT_MS,
            maxSessions: Int = MAX_TCP_SESSIONS
        ): Int {
            var removed = 0
            val iterator = sessions.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                if (nowElapsedMs - entry.value.lastTouchedElapsedMs > idleTimeoutMs) {
                    iterator.remove()
                    removed++
                }
            }
            if (sessions.size > maxSessions) {
                val excess = sessions.size - maxSessions
                val oldestKeys = sessions.entries
                    .sortedBy { it.value.lastTouchedElapsedMs }
                    .take(excess)
                    .map { it.key }
                oldestKeys.forEach { key ->
                    if (sessions.remove(key) != null) removed++
                }
            }
            return removed
        }

        internal fun createBoundedDnsExecutor(): ThreadPoolExecutor {
            val counter = AtomicInteger(1)
            return ThreadPoolExecutor(
                DNS_CORE_THREADS,
                DNS_MAX_THREADS,
                30L,
                TimeUnit.SECONDS,
                LinkedBlockingQueue(DNS_QUEUE_CAPACITY),
                { r -> Thread(r, "monolite-dns-worker-${counter.getAndIncrement()}").apply { isDaemon = true } },
                ThreadPoolExecutor.DiscardOldestPolicy()
            )
        }

        @Suppress("DEPRECATION")
        private fun findUnderlyingNonVpnNetwork(cm: ConnectivityManager): Network? {
            val active = cm.activeNetwork
            if (active != null) {
                val activeCaps = cm.getNetworkCapabilities(active)
                if (activeCaps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) != true) {
                    return active
                }
            }
            val candidates = runCatching { cm.allNetworks }.getOrDefault(emptyArray())
            return candidates.firstOrNull { net ->
                val caps = cm.getNetworkCapabilities(net) ?: return@firstOrNull false
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            } ?: candidates.firstOrNull { net ->
                val caps = cm.getNetworkCapabilities(net) ?: return@firstOrNull false
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            }
        }

        private const val TUN_IPV4_CLIENT = "10.111.222.1"
        private const val TUN_IPV4_DNS = "10.111.222.2"
        private const val TUN_IPV6_CLIENT = "fd00:111:222::1"
        private const val TUN_IPV6_DNS = "fd00:111:222::2"

        private val tunIpv4DnsBytes = InetAddress.getByName(TUN_IPV4_DNS).address
        private val tunIpv6DnsBytes = InetAddress.getByName(TUN_IPV6_DNS).address

        const val ACTION_START = "com.example.blocker.action.VPN_START"
        const val ACTION_STOP = "com.example.blocker.action.VPN_STOP"
        const val ACTION_LOCK_NOW = "com.example.blocker.action.VPN_LOCK_NOW"
        const val ACTION_REFRESH_RULES = "com.example.blocker.action.VPN_REFRESH_RULES"
        private const val EXTRA_STARTED_IN_FOREGROUND = "extra_started_in_foreground"

        @Volatile
        private var activeInstance: MonoliteDnsVpnService? = null

        private val _status = MutableStateFlow(VpnBlockerStatus())
        val status: StateFlow<VpnBlockerStatus> = _status.asStateFlow()

        private fun defaultUpstreamServers(): List<InetAddress> = listOf(
            InetAddress.getByAddress(byteArrayOf(1, 1, 1, 1)),
            InetAddress.getByAddress(byteArrayOf(8, 8, 8, 8)),
            // Fallback IPv6 resolvers for IPv6-only networks
            InetAddress.getByName("2606:4700:4700::1111"),
            InetAddress.getByName("2001:4860:4860::8888")
        )

        fun isVpnConsentGranted(context: Context): Boolean = prepare(context) == null

        fun refreshPrivateDnsObservation(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            // M5: Observe Private DNS strictly from the underlying non-VPN network.
            val underlying = findUnderlyingNonVpnNetwork(cm) ?: return
            val lp = cm.getLinkProperties(underlying) ?: return
            _status.update {
                it.copy(
                    isPrivateDnsActive = lp.isPrivateDnsActive,
                    privateDnsServerName = lp.privateDnsServerName
                )
            }
        }

        private fun ensureShieldAlertChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel(SHIELD_ALERT_CHANNEL_ID) != null) return
            val channel = NotificationChannel(
                SHIELD_ALERT_CHANNEL_ID,
                "Blocked Website Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "High-priority alerts when a blocked website is accessed while locked."
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }

        fun start(context: Context) {
            if (prepare(context) != null) {
                _status.update { it.copy(isRunning = false) }
                return
            }
            ensureNotificationChannel(context)
            val intent = Intent(context, MonoliteDnsVpnService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_STARTED_IN_FOREGROUND, true)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val running = activeInstance
            if (running != null) {
                running.requestStopAsync()
            } else {
                runCatching { context.stopService(Intent(context, MonoliteDnsVpnService::class.java)) }
                _status.update { it.copy(isRunning = false) }
            }
        }

        fun refreshRulesIfRunning(context: Context) {
            if (!_status.value.isRunning) return
            val running = activeInstance
            if (running != null) {
                running.scheduleReestablish()
            } else {
                val intent = Intent(context, MonoliteDnsVpnService::class.java).apply {
                    action = ACTION_REFRESH_RULES
                    putExtra(EXTRA_STARTED_IN_FOREGROUND, true)
                }
                runCatching { ContextCompat.startForegroundService(context, intent) }
            }
        }

        fun ensureNotificationChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) != null) return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Website Blocker VPN",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Persistent status for Monolite local on-device DNS website blocker."
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }
}
