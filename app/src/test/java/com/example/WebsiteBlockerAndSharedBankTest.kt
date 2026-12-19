package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.blocker.DnsPacketCodec
import com.example.data.BlockedDomainEntity
import com.example.data.DomainMatcher
import com.example.data.MonoliteDao
import com.example.data.MonoliteDatabase
import com.example.data.MonoliteRepository
import com.example.data.PomodoroTimerStore
import com.example.data.ScreenAllowanceStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.Calendar
import java.util.TimeZone
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WebsiteBlockerAndSharedBankTest {

    private lateinit var context: Context
    private lateinit var db: MonoliteDatabase
    private lateinit var dao: MonoliteDao
    private lateinit var clock: TestMonoliteClock
    private lateinit var timerStore: PomodoroTimerStore
    private lateinit var allowanceStore: ScreenAllowanceStore
    private lateinit var repo: MonoliteRepository
    private lateinit var originalTz: TimeZone
    private lateinit var suffix: String

    @Before
    fun setUp() {
        originalTz = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Kolkata"))
        context = ApplicationProvider.getApplicationContext()
        suffix = UUID.randomUUID().toString()
        clock = TestMonoliteClock()
        clock.setDateTime(2026, Calendar.DECEMBER, 15, 11, 0, 0, "Asia/Kolkata")

        db = Room.inMemoryDatabaseBuilder(context, MonoliteDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.monoliteDao()

        timerStore = PomodoroTimerStore(context, clock, "web_pomo_$suffix", scheduleAlarms = false)
        allowanceStore = ScreenAllowanceStore(context, clock, "web_allow_$suffix", timerStore)
        repo = MonoliteRepository(context, dao, clock, "web_repo_$suffix", allowanceStore)
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteSharedPreferences("web_pomo_$suffix")
        context.deleteSharedPreferences("web_allow_$suffix")
        context.deleteSharedPreferences("web_repo_$suffix")
        TimeZone.setDefault(originalTz)
    }

    @Test
    fun domainMatcher_normalizesInputsAndEnforcesStrictDomainBoundaries() {
        assertEquals("youtube.com", DomainMatcher.normalizeDomainInput("https://WWW.YouTube.com/watch?v=abc"))
        assertEquals("m.youtube.com", DomainMatcher.normalizeDomainInput("m.youtube.com:443/shorts"))
        assertNull(DomainMatcher.normalizeDomainInput("notadomain"))
        assertNull(DomainMatcher.normalizeDomainInput("192.168.1.1"))
        assertNull(DomainMatcher.normalizeDomainInput("   "))

        // Subdomain inclusion vs exact boundary
        assertTrue(DomainMatcher.matchesRule("youtube.com", "youtube.com", includeSubdomains = true))
        assertTrue(DomainMatcher.matchesRule("m.youtube.com", "youtube.com", includeSubdomains = true))
        assertTrue(DomainMatcher.matchesRule("www.youtube.com", "youtube.com", includeSubdomains = true))
        assertFalse(DomainMatcher.matchesRule("notyoutube.com", "youtube.com", includeSubdomains = true))
        assertFalse(DomainMatcher.matchesRule("m.youtube.com", "youtube.com", includeSubdomains = false))
    }

    @Test
    fun dnsPacketCodec_parsesIpv4QuerySynthesizesBlocksAndClampsUpstreamTtls() {
        val rawQueryPacket = buildSampleIpv4UdpDnsQuery("m.youtube.com", DnsPacketCodec.QTYPE_A)
        val parsed = DnsPacketCodec.parseIpUdpDnsPacket(rawQueryPacket)
        assertNotNull(parsed)
        assertEquals("m.youtube.com", parsed!!.queryDomain)
        assertEquals(DnsPacketCodec.QTYPE_A, parsed.qType)

        // Blocked A response -> 12+question+16 bytes, Answer IP 0.0.0.0 & TTL = 1s
        val blockedA = DnsPacketCodec.buildBlockedDnsPayload(parsed, ttlSeconds = 1L)
        val ttlInAnswer = ByteBuffer.wrap(blockedA, parsed.questionEndOffset + 6, 4).int
        assertEquals(1, ttlInAnswer)
        val resolvedIp = blockedA.copyOfRange(blockedA.size - 4, blockedA.size)
        assertTrue(resolvedIp.contentEquals(byteArrayOf(0, 0, 0, 0)))

        // Blocked HTTPS (type 65) -> NXDOMAIN (RCODE=3)
        val httpsQuery = buildSampleIpv4UdpDnsQuery("youtube.com", DnsPacketCodec.QTYPE_HTTPS)
        val parsedHttps = DnsPacketCodec.parseIpUdpDnsPacket(httpsQuery)!!
        val blockedHttps = DnsPacketCodec.buildBlockedDnsPayload(parsedHttps, ttlSeconds = 1L)
        assertEquals(0x03, blockedHttps[3].toInt() and 0x0F)

        // Clamp high upstream TTL (3600s) down to 1s so OS DNS cache expires on unlock lock/expiry
        val fakeUpstream = buildUpstreamAnswerWithTtl(parsed, ttlSeconds = 3600)
        val clamped = DnsPacketCodec.clampAnswerTtls(fakeUpstream, maxTtlSeconds = 1L)
        val clampedTtl = ByteBuffer.wrap(clamped, parsed.questionEndOffset + 6, 4).int
        assertEquals(1, clampedTtl)

        // Wrap back as valid IPv4/UDP response swapping src & dst
        val responsePacket = DnsPacketCodec.buildUdpResponsePacket(parsed, clamped)
        assertEquals(10, responsePacket[12].toInt() and 0xFF)
        assertEquals(2, responsePacket[15].toInt() and 0xFF)
    }

    @Test
    fun sharedScreentimeBank_deductsOncePerSecondAcrossAppAndWebsitesAndForfeitsRestBonus() {
        // Stack 120 seconds, spend 30 seconds on an active pass
        allowanceStore.grantFocusReward(120L)
        allowanceStore.spendFromBank(30L)
        assertEquals(30L, allowanceStore.readSnapshot().remainingUnlockSeconds)

        // Simulate App Blocker + Website Blocker both ticking inside the SAME real second
        clock.advanceSeconds(1)
        val tick1 = allowanceStore.consumeSharedScreenSecondIfNeeded()
        val tick2 = allowanceStore.consumeSharedScreenSecondIfNeeded()
        assertEquals(29L, tick1)
        assertEquals(29L, tick2) // No double deduction!

        // Start a rest timer, then access a blocked website -> rest bonus must be forfeited
        timerStore.selectPreset(25, 10, "Custom")
        timerStore.start()
        clock.advanceMinutes(25)
        timerStore.claimExpiredInterval()
        timerStore.start()

        allowanceStore.recordBlockedWebsiteAccess("youtube.com")
        clock.advanceMinutes(10)
        val restClaim = timerStore.claimExpiredInterval()!!
        assertTrue(restClaim.completedSnapshot.usedBlockedAppDuringBreak)
    }

    @Test
    fun repositoryBlockedDomains_persistsPredefinedCustomSubdomainsAndRemoval() = runBlocking {
        repo.togglePredefinedBlockedDomain("youtube.com", "YouTube", enabled = true)
        repo.addCustomBlockedDomain("HTTPS://News.YCombinator.com/top", includeSubdomains = false)

        val all = dao.observeBlockedDomains().first()
        assertEquals(2, all.size)
        val custom = all.first { it.domain == "news.ycombinator.com" }
        assertFalse(custom.includeSubdomains)
        assertFalse(custom.isPredefined)

        repo.setBlockedDomainEnabled(BlockedDomainEntity("youtube.com", "YouTube", isEnabled = true, isPredefined = true), false)
        assertEquals(1, dao.getEnabledBlockedDomainsOnce().size)

        repo.removeBlockedDomain("news.ycombinator.com")
        assertNull(dao.getBlockedDomainByName("news.ycombinator.com"))
    }

    @Test
    fun websiteBrowserSession_persistsPast30sWithoutFreshDnsQueriesAndClearsOnExitOrLock() {
        allowanceStore.grantFocusReward(600L)
        allowanceStore.spendFromBank(300L)
        allowanceStore.recordBlockedWebsiteAccess("youtube.com")

        // Advance well past old 30s DNS window with ZERO new DNS queries
        clock.advanceSeconds(95)
        assertEquals("youtube.com", allowanceStore.getActiveWebsiteBrowserSessionDomain())
        assertEquals("youtube.com", allowanceStore.getRecentBlockedWebsiteDomain())

        // Consuming shared seconds continues cleanly beyond 30s
        val remaining = allowanceStore.consumeSharedScreenSecondIfNeeded()
        assertEquals(299L, remaining)

        // Switching out of the browser clears the active website session
        allowanceStore.clearActiveWebsiteBrowserSession()
        assertNull(allowanceStore.getActiveWebsiteBrowserSessionDomain())

        // Re-entering and returning pass to bank also clears cleanly
        allowanceStore.recordBlockedWebsiteAccess("reddit.com")
        allowanceStore.returnActivePassToBank()
        assertNull(allowanceStore.getActiveWebsiteBrowserSessionDomain())
        assertEquals(0L, allowanceStore.readSnapshot().remainingUnlockSeconds)
    }

    @Test
    fun dnsPacketCodec_parsesAndBuildsIpv6UdpAndIpv4Ipv6TcpDnsPackets() {
        // IPv6 UDP query -> parse & synthesize AAAA :: block + response packet
        val ipv6UdpQuery = buildSampleIpv6UdpDnsQuery("youtube.com", DnsPacketCodec.QTYPE_AAAA)
        val parsedV6 = DnsPacketCodec.parseIpUdpDnsPacket(ipv6UdpQuery)
        assertNotNull(parsedV6)
        assertTrue(parsedV6!!.isIpv6)
        assertEquals("youtube.com", parsedV6.queryDomain)
        val blockedV6Payload = DnsPacketCodec.buildBlockedDnsPayload(parsedV6, ttlSeconds = 1L)
        val responseV6Udp = DnsPacketCodec.buildUdpResponsePacket(parsedV6, blockedV6Payload)
        assertEquals(0x60, responseV6Udp[0].toInt() and 0xF0)
        assertEquals(17, responseV6Udp[6].toInt() and 0xFF) // UDP next-header

        // IPv4 TCP SYN -> SYN|ACK response -> DNS query TCP framing
        val src4 = byteArrayOf(10, 111, 222.toByte(), 1)
        val dst4 = byteArrayOf(10, 111, 222.toByte(), 2)
        val synV4 = DnsPacketCodec.buildIpv4TcpPacket(
            srcAddr = src4,
            dstAddr = dst4,
            srcPort = 54321,
            dstPort = 53,
            seqNumber = 1000L,
            ackNumber = 0L,
            flags = DnsPacketCodec.TCP_FLAG_SYN
        )
        val parsedSynV4 = DnsPacketCodec.parseIpTcpDnsPacket(synV4)
        assertNotNull(parsedSynV4)
        assertFalse(parsedSynV4!!.isIpv6)
        assertTrue(parsedSynV4.isSyn)
        assertEquals(53, parsedSynV4.dstPort)

        val synAckV4 = DnsPacketCodec.buildTcpResponsePacket(
            request = parsedSynV4,
            seqNumber = 5000L,
            ackNumber = parsedSynV4.seqNumber + 1L,
            flags = DnsPacketCodec.TCP_FLAG_SYN or DnsPacketCodec.TCP_FLAG_ACK
        )
        assertEquals(6, synAckV4[9].toInt() and 0xFF) // TCP protocol
        assertEquals(DnsPacketCodec.TCP_FLAG_SYN or DnsPacketCodec.TCP_FLAG_ACK, synAckV4[33].toInt() and 0x3F)

        // IPv6 TCP SYN -> parse & build SYN|ACK
        val src6 = java.net.InetAddress.getByName("fd00:111:222::1").address
        val dst6 = java.net.InetAddress.getByName("fd00:111:222::2").address
        val synV6 = DnsPacketCodec.buildIpv6TcpPacket(
            srcAddr = src6,
            dstAddr = dst6,
            srcPort = 55111,
            dstPort = 53,
            seqNumber = 2000L,
            ackNumber = 0L,
            flags = DnsPacketCodec.TCP_FLAG_SYN
        )
        val parsedSynV6 = DnsPacketCodec.parseIpTcpDnsPacket(synV6)
        assertNotNull(parsedSynV6)
        assertTrue(parsedSynV6!!.isIpv6)
        assertTrue(parsedSynV6.isSyn)
        val rstV6 = DnsPacketCodec.buildTcpResponsePacket(
            request = parsedSynV6,
            seqNumber = 0L,
            ackNumber = 2001L,
            flags = DnsPacketCodec.TCP_FLAG_RST or DnsPacketCodec.TCP_FLAG_ACK
        )
        assertEquals(6, rstV6[6].toInt() and 0xFF)
        assertEquals(DnsPacketCodec.TCP_FLAG_RST or DnsPacketCodec.TCP_FLAG_ACK, rstV6[53].toInt() and 0x3F)
    }

    private fun buildSampleIpv4UdpDnsQuery(domain: String, qType: Int): ByteArray {
        val dns = buildDnsQueryBytes(domain, qType)
        val udpLen = 8 + dns.size
        val totalLen = 20 + udpLen
        return ByteBuffer.allocate(totalLen).apply {
            put(0x45.toByte())
            put(0)
            putShort(totalLen.toShort())
            putShort(0)
            putShort(0)
            put(64)
            put(17) // UDP
            putShort(0)
            put(byteArrayOf(10, 111, 222.toByte(), 1))
            put(byteArrayOf(10, 111, 222.toByte(), 2))
            putShort(51234.toShort())
            putShort(53.toShort())
            putShort(udpLen.toShort())
            putShort(0)
            put(dns)
        }.array()
    }

    private fun buildSampleIpv6UdpDnsQuery(domain: String, qType: Int): ByteArray {
        val dns = buildDnsQueryBytes(domain, qType)
        val src6 = java.net.InetAddress.getByName("fd00:111:222::1").address
        val dst6 = java.net.InetAddress.getByName("fd00:111:222::2").address
        return DnsPacketCodec.buildIpv6UdpPacket(
            srcAddr = src6,
            dstAddr = dst6,
            srcPort = 52345,
            dstPort = 53,
            payload = dns
        )
    }

    private fun buildDnsQueryBytes(domain: String, qType: Int): ByteArray {
        return ByteArrayOutputStream().apply {
            write(0x12); write(0x34) // TxID
            write(0x01); write(0x00) // Standard recursive query
            write(0x00); write(0x01) // QDCOUNT = 1
            write(0x00); write(0x00) // ANCOUNT
            write(0x00); write(0x00) // NSCOUNT
            write(0x00); write(0x00) // ARCOUNT
            domain.split('.').forEach { label ->
                val bytes = label.toByteArray(Charsets.US_ASCII)
                write(bytes.size)
                write(bytes)
            }
            write(0x00)
            write((qType ushr 8) and 0xFF); write(qType and 0xFF)
            write(0x00); write(0x01) // IN
        }.toByteArray()
    }

    private fun buildUpstreamAnswerWithTtl(parsed: com.example.blocker.ParsedDnsPacket, ttlSeconds: Int): ByteArray {
        val question = parsed.dnsPayload.copyOfRange(12, parsed.questionEndOffset)
        return ByteBuffer.allocate(12 + question.size + 16).apply {
            putShort(parsed.transactionId.toShort())
            putShort(0x8180.toShort())
            putShort(1)
            putShort(1)
            putShort(0)
            putShort(0)
            put(question)
            putShort(0xC00C.toShort())
            putShort(1)
            putShort(1)
            putInt(ttlSeconds)
            putShort(4)
            put(byteArrayOf(142.toByte(), 250.toByte(), 1, 1))
        }.array()
    }
}
