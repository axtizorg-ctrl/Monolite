package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.blocker.DnsPacketCodec
import com.example.blocker.MonoliteDnsVpnService
import com.example.blocker.ParsedTcpPacket
import com.example.data.HabitScheduleType
import com.example.data.HabitType
import com.example.data.MonoliteDatabase
import com.example.data.MonoliteRepository
import com.example.data.PomodoroTimerStore
import com.example.data.ScreenAllowanceStore
import com.example.data.StreakCalculator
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
import java.net.InetAddress
import java.nio.ByteBuffer
import java.util.Calendar
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StageBStabilityTest {

    private lateinit var context: Context
    private lateinit var db: MonoliteDatabase
    private lateinit var clock: TestMonoliteClock
    private lateinit var allowanceStore: ScreenAllowanceStore
    private lateinit var repo: MonoliteRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val id = UUID.randomUUID().toString()
        clock = TestMonoliteClock()
        clock.setDateTime(2026, Calendar.DECEMBER, 18, 12, 0, 0)
        db = Room.inMemoryDatabaseBuilder(context, MonoliteDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        allowanceStore = ScreenAllowanceStore(context, clock = clock, prefsName = "stage_b_allow_$id")
        repo = MonoliteRepository(
            context = context,
            dao = db.monoliteDao(),
            clock = clock,
            prefsName = "stage_b_prefs_$id",
            allowanceStoreOverride = allowanceStore,
            database = db
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    // --- #6: PomodoroTimerStore.selectPreset clears session token & persists linked task / break penalty ---

    @Test
    fun fix6_pomodoroTimerStore_selectPresetClearsTokenAndPersistsLinkedTaskAndPenalty() {
        val prefsName = "pomo_fix6_${UUID.randomUUID()}"
        val store1 = PomodoroTimerStore(context, clock = clock, prefsName = prefsName, scheduleAlarms = false)
        store1.start()
        val startedToken = store1.readSnapshot().completionToken
        assertTrue(startedToken.isNotBlank())

        store1.pause()
        store1.selectPreset(focusMinutes = 40, restMinutes = 10, presetName = "Deep")
        val afterPreset = store1.readSnapshot()
        assertEquals("", afterPreset.completionToken)
        assertEquals(40, afterPreset.uiState.targetMinutes)
        assertEquals(10, afterPreset.uiState.restMinutes)

        store1.setLinkedTask(99L, "Ship release", "Normal")
        store1.enterBreakPhase()
        store1.setLinkedTask(99L, "Ship release", "Normal")
        store1.start()
        store1.markBlockedAppUsedDuringBreak()

        // Re-read from a fresh instance backed by the same SharedPreferences
        val store2 = PomodoroTimerStore(context, clock = clock, prefsName = prefsName, scheduleAlarms = false)
        val reloaded = store2.readSnapshot().uiState
        assertEquals(99L, reloaded.linkedTaskId)
        assertEquals("Ship release", reloaded.linkedTaskTitle)
        assertEquals("Normal", reloaded.linkedTaskSource)
        assertTrue(reloaded.usedBlockedAppDuringBreak)
    }

    // --- #11: Expired intervals report hasExpiredJustNow cleanly so reset/skip finishes before reset ---

    @Test
    fun fix11_pomodoroTimerStore_expiredSessionNotLostBeforeFinalization() {
        val prefsName = "pomo_fix11_${UUID.randomUUID()}"
        val store = PomodoroTimerStore(context, clock = clock, prefsName = prefsName, scheduleAlarms = false)
        store.selectPreset(focusMinutes = 1, restMinutes = 5, presetName = "Quick")
        store.start()
        clock.advanceSeconds(65L)

        val snap = store.readSnapshot()
        assertTrue(snap.hasExpiredJustNow)
        assertEquals(0L, snap.uiState.remainingSeconds)
        assertEquals(60L, snap.uiState.elapsedSeconds)

        // Claiming expired interval records full focus duration and enters break cleanly
        val claimed = store.claimExpiredInterval()
        assertNotNull(claimed)
        assertEquals(60L, claimed!!.completedSnapshot.elapsedSeconds)
        assertTrue(claimed.nextUiState.isBreakPhase)
    }

    // --- #12 & #34: Authoritative DB evaluation and toggle behavior ---

    @Test
    fun fix12_and_fix34_authoritativeToggleAndDailyEvaluationReadFromDatabase() = runBlocking {
        val routineId = repo.createRoutine("Morning", "Anchor", "pillar")
        repo.addTask(routineId, "Hydrate", xp = 25)
        val hydrateTask = db.monoliteDao().getAllTasksOnce().single { it.title == "Hydrate" }
        val toggled = repo.toggleTask(hydrateTask)
        assertTrue(toggled?.isCompleted == true)
        val toggledBack = repo.toggleTask(hydrateTask)
        assertFalse(toggledBack?.isCompleted == true)

        // Complete task directly in DB and evaluate authoritatively
        repo.toggleTask(hydrateTask)
        repo.addTask(null, "Deep Work", xp = 75) // uncompleted -> total 100 XP, earned 25 XP -> 25%
        repo.evaluateCurrentDayAuthoritative(note = "Verified DB", resetCheckboxesAfter = true)

        val evaluations = db.monoliteDao().observeDailyEvaluations().first()
        val latest = evaluations.first()
        assertEquals(25, latest.earnedXp)
        assertEquals(100, latest.totalPlannedXp)
        assertEquals(25, latest.completionPercent)
        assertEquals(1, latest.completedTasksCount)
        assertEquals(2, latest.totalTasksCount)
        assertEquals("SPARK", latest.rankTitle)

        // Checkboxes were reset atomically inside same transaction
        val remainingTasks = db.monoliteDao().getAllTasksOnce()
        assertTrue(remainingTasks.all { !it.isCompleted })
    }

    // --- #13: Archiving and restoring a habit preserves streak across archived intervals ---

    @Test
    fun fix13_archivingAndRestoringHabit_preservesStreakAcrossArchivedDays() = runBlocking {
        clock.setDateTime(2026, Calendar.DECEMBER, 14, 9, 0, 0)
        val habitId = repo.createHabit(
            title = "Read",
            description = "20m",
            habitType = HabitType.QUANTITY,
            expectedValue = 1.0,
            unitLabel = "done",
            maxXp = 20,
            scheduleType = HabitScheduleType.DAILY,
            weekdaysMask = 0x7F,
            intervalDays = 1,
            startDateKey = "2026-12-14",
            endDateKey = null
        )
        // Complete Dec 14 and Dec 15
        repo.logHabitQuantityProgress(habitId, 1.0, dateKey = "2026-12-14")
        clock.setDateTime(2026, Calendar.DECEMBER, 15, 9, 0, 0)
        repo.logHabitQuantityProgress(habitId, 1.0, dateKey = "2026-12-15")

        // Archive on Dec 16 -> should open pause/archive interval so Dec 16..19 aren't missed
        clock.setDateTime(2026, Calendar.DECEMBER, 16, 10, 0, 0)
        val archived = repo.toggleHabitArchived(habitId)
        assertTrue(archived?.isArchived == true)

        // Restore on Dec 20 and complete Dec 20..21
        clock.setDateTime(2026, Calendar.DECEMBER, 20, 8, 0, 0)
        val restored = repo.toggleHabitArchived(habitId)
        assertFalse(restored?.isArchived == true)
        repo.logHabitQuantityProgress(habitId, 1.0, dateKey = "2026-12-20")
        clock.setDateTime(2026, Calendar.DECEMBER, 21, 8, 0, 0)
        repo.logHabitQuantityProgress(habitId, 1.0, dateKey = "2026-12-21")

        val habit = db.monoliteDao().getHabitById(habitId)!!
        val occs = db.monoliteDao().getHabitOccurrencesOnce(habitId)
        val pauses = db.monoliteDao().getHabitPauseIntervalsOnce(habitId)
        val summary = StreakCalculator.computeScheduledHabitStreak(
            habit = habit,
            occurrences = occs,
            todayDateKey = "2026-12-21",
            pauseIntervals = pauses
        )
        // Dec 14, Dec 15, Dec 20, Dec 21 = 4 completed scheduled days uninterrupted by Dec 16..19 archive
        assertEquals(4, summary.currentStreak)
        assertEquals(4, summary.longestStreak)
    }

    // --- #26: StreakCalculator bounds scan window to avoid multi-decade loops ---

    @Test
    fun fix26_streakCalculator_handlesVeryOldStartDateFast() {
        val oldHabit = com.example.data.HabitEntity(
            id = 55L,
            title = "Ancient",
            habitType = HabitType.QUANTITY.name,
            expectedValue = 1.0,
            unitLabel = "rep",
            maxXp = 10,
            startDateKey = "1900-01-01",
            scheduleType = HabitScheduleType.DAILY.name,
            weekdaysMask = 0x7F,
            createdAt = 1L
        )
        val startNs = System.nanoTime()
        val streak = StreakCalculator.computeScheduledHabitStreak(
            habit = oldHabit,
            occurrences = emptyList(),
            todayDateKey = "2026-12-18",
            pauseIntervals = emptyList()
        )
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
        assertEquals(0, streak.currentStreak)
        assertTrue("Expected bounded streak scan < 500ms, took ${elapsedMs}ms", elapsedMs < 500L)
    }

    // --- #21 & VPN website connectivity fixes ---

    @Test
    fun fix21_and_vpnConnectivity_tcpAndTruncatedDnsPacketHandling() {
        val srcIp = InetAddress.getByName("10.111.222.1").address
        val dstIp = InetAddress.getByName("10.111.222.2").address

        // 1. Oversized UDP DNS response -> buildTruncatedDnsPayload sets TC=1 (0x0200) & RCODE=0
        val udpQuery = DnsPacketCodec.buildTestIpv4DnsQueryPacket("example.com")
        val parsedUdp = DnsPacketCodec.parseIpUdpDnsPacket(udpQuery)!!
        val tcPayload = DnsPacketCodec.buildTruncatedDnsPayload(parsedUdp)
        val tcFlags = DnsPacketCodec.readUInt16(tcPayload, 2)
        assertTrue((tcFlags and 0x8000) != 0) // QR=1
        assertTrue((tcFlags and 0x0200) != 0) // TC=1
        assertEquals(0, DnsPacketCodec.readDnsRcode(tcPayload))

        // 2. Non-53 TCP SYN probe (Android Opportunistic DoT port 853) -> immediate RST|ACK
        val dotSynRaw = DnsPacketCodec.buildIpv4TcpPacket(
            srcAddr = srcIp,
            dstAddr = dstIp,
            srcPort = 44001,
            dstPort = 853,
            seqNumber = 1000L,
            ackNumber = 0L,
            flags = DnsPacketCodec.TCP_FLAG_SYN
        )
        val parsedDotSyn = DnsPacketCodec.parseIpTcpPacket(dotSynRaw, dnsPortOnly = false)
        assertNotNull(parsedDotSyn)
        val sessions = mutableMapOf<MonoliteDnsVpnService.TcpFlowKey, MonoliteDnsVpnService.TcpDnsSession>()
        val dotOutcome = MonoliteDnsVpnService.processTcpPacketState(parsedDotSyn!!, sessions, nowElapsedMs = 100L)
        assertEquals(1, dotOutcome.immediatePackets.size)
        val dotReply = DnsPacketCodec.parseIpTcpPacket(dotOutcome.immediatePackets.first(), dnsPortOnly = false)!!
        assertTrue(dotReply.isRst)
        assertTrue(dotReply.isAck)
        assertTrue(sessions.isEmpty())

        // 3. Port 53 SYN + Retransmitted SYN keeps original server seq & ACK numbers (#21)
        val syn53Raw = DnsPacketCodec.buildIpv4TcpPacket(
            srcAddr = dstIp,
            dstAddr = srcIp,
            srcPort = 53,
            dstPort = 53,
            seqNumber = 5000L,
            ackNumber = 0L,
            flags = DnsPacketCodec.TCP_FLAG_SYN
        ).let {
            DnsPacketCodec.buildIpv4TcpPacket(
                srcAddr = srcIp,
                dstAddr = dstIp,
                srcPort = 45000,
                dstPort = 53,
                seqNumber = 5000L,
                ackNumber = 0L,
                flags = DnsPacketCodec.TCP_FLAG_SYN
            )
        }
        val parsedSyn53 = DnsPacketCodec.parseIpTcpPacket(syn53Raw, dnsPortOnly = true)!!
        val synOutcome1 = MonoliteDnsVpnService.processTcpPacketState(parsedSyn53, sessions, nowElapsedMs = 200L)
        val synAck1 = DnsPacketCodec.parseIpTcpPacket(synOutcome1.immediatePackets.single())!!
        val synOutcome2 = MonoliteDnsVpnService.processTcpPacketState(parsedSyn53, sessions, nowElapsedMs = 250L)
        val synAck2 = DnsPacketCodec.parseIpTcpPacket(synOutcome2.immediatePackets.single())!!
        assertEquals(synAck1.seqNumber, synAck2.seqNumber)
        assertEquals(synAck1.ackNumber, synAck2.ackNumber)

        // 4. Invalid TCP DNS declared length (< 12 bytes) -> RST|ACK and session removed (#21)
        val badFramedPayload = byteArrayOf(0x00, 0x04, 0x01, 0x02, 0x03, 0x04)
        val badDataPkt = DnsPacketCodec.buildIpv4TcpPacket(
            srcAddr = srcIp,
            dstAddr = dstIp,
            srcPort = 45000,
            dstPort = 53,
            seqNumber = 5001L,
            ackNumber = synAck1.seqNumber + 1L,
            flags = DnsPacketCodec.TCP_FLAG_PSH or DnsPacketCodec.TCP_FLAG_ACK,
            payload = badFramedPayload
        )
        val parsedBadData = DnsPacketCodec.parseIpTcpPacket(badDataPkt, dnsPortOnly = true)!!
        val badOutcome = MonoliteDnsVpnService.processTcpPacketState(parsedBadData, sessions, nowElapsedMs = 300L)
        val badReply = DnsPacketCodec.parseIpTcpPacket(badOutcome.immediatePackets.single())!!
        assertTrue(badReply.isRst)
        assertTrue(sessions.isEmpty())

        // 5. Valid TCP DNS flow -> completed query + graceful FIN|ACK teardown when closing = true (no ECONNRESET)
        val synGood = DnsPacketCodec.parseIpTcpPacket(
            DnsPacketCodec.buildIpv4TcpPacket(
                srcAddr = srcIp,
                dstAddr = dstIp,
                srcPort = 45001,
                dstPort = 53,
                seqNumber = 9000L,
                ackNumber = 0L,
                flags = DnsPacketCodec.TCP_FLAG_SYN
            )
        )!!
        val goodSynOutcome = MonoliteDnsVpnService.processTcpPacketState(synGood, sessions, nowElapsedMs = 400L)
        val goodSynAck = DnsPacketCodec.parseIpTcpPacket(goodSynOutcome.immediatePackets.single())!!

        val dnsRaw = parsedUdp.dnsPayload
        val framedQuery = ByteBuffer.allocate(2 + dnsRaw.size)
            .putShort(dnsRaw.size.toShort())
            .put(dnsRaw)
            .array()
        val dataGood = DnsPacketCodec.parseIpTcpPacket(
            DnsPacketCodec.buildIpv4TcpPacket(
                srcAddr = srcIp,
                dstAddr = dstIp,
                srcPort = 45001,
                dstPort = 53,
                seqNumber = 9001L,
                ackNumber = goodSynAck.seqNumber + 1L,
                flags = DnsPacketCodec.TCP_FLAG_PSH or DnsPacketCodec.TCP_FLAG_ACK,
                payload = framedQuery
            )
        )!!
        val dataOutcome = MonoliteDnsVpnService.processTcpPacketState(dataGood, sessions, nowElapsedMs = 410L)
        assertNotNull(dataOutcome.dnsQueryPayload)
        val activeSession = dataOutcome.session!!
        assertTrue(activeSession.completed)

        // Simulate service having sent PSH|ACK|FIN response and marking closing = true
        activeSession.closing = true
        activeSession.serverSeq = (activeSession.serverSeq + 45L) and 0xFFFFFFFFL
        val clientFin = DnsPacketCodec.parseIpTcpPacket(
            DnsPacketCodec.buildIpv4TcpPacket(
                srcAddr = srcIp,
                dstAddr = dstIp,
                srcPort = 45001,
                dstPort = 53,
                seqNumber = dataOutcome.session.clientNextSeq,
                ackNumber = activeSession.serverSeq,
                flags = DnsPacketCodec.TCP_FLAG_FIN or DnsPacketCodec.TCP_FLAG_ACK
            )
        )!!
        val finOutcome = MonoliteDnsVpnService.processTcpPacketState(clientFin, sessions, nowElapsedMs = 420L)
        val finReply = DnsPacketCodec.parseIpTcpPacket(finOutcome.immediatePackets.single())!!
        assertTrue(finReply.isAck)
        assertFalse(finReply.isRst)
        assertTrue(sessions.isEmpty())
    }
}
