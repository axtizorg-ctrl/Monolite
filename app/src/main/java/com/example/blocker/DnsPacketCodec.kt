package com.example.blocker

import java.net.InetAddress
import java.nio.ByteBuffer
import java.util.Locale

data class ParsedDnsPacket(
    val isIpv6: Boolean,
    val srcAddress: ByteArray,
    val dstAddress: ByteArray,
    val srcPort: Int,
    val dstPort: Int,
    val dnsPayload: ByteArray,
    val transactionId: Int,
    val flags: Int,
    val queryDomain: String,
    val qType: Int,
    val qClass: Int,
    val questionEndOffset: Int
)

data class ParsedTcpPacket(
    val isIpv6: Boolean,
    val srcAddress: ByteArray,
    val dstAddress: ByteArray,
    val srcPort: Int,
    val dstPort: Int,
    val seqNumber: Long,
    val ackNumber: Long,
    val flags: Int,
    val payload: ByteArray
) {
    val isSyn: Boolean get() = (flags and DnsPacketCodec.TCP_FLAG_SYN) != 0
    val isAck: Boolean get() = (flags and DnsPacketCodec.TCP_FLAG_ACK) != 0
    val isFin: Boolean get() = (flags and DnsPacketCodec.TCP_FLAG_FIN) != 0
    val isRst: Boolean get() = (flags and DnsPacketCodec.TCP_FLAG_RST) != 0
    val isPsh: Boolean get() = (flags and DnsPacketCodec.TCP_FLAG_PSH) != 0
}

object DnsPacketCodec {
    const val QTYPE_A = 1
    const val QTYPE_AAAA = 28
    const val QTYPE_HTTPS = 65
    const val TCP_FLAG_FIN = 0x01
    const val TCP_FLAG_SYN = 0x02
    const val TCP_FLAG_RST = 0x04
    const val TCP_FLAG_PSH = 0x08
    const val TCP_FLAG_ACK = 0x10
    private const val RR_TYPE_OPT = 41
    private const val DEFAULT_DNS_PORT = 53

    fun parseIpUdpDnsPacket(rawPacket: ByteArray, length: Int = rawPacket.size): ParsedDnsPacket? {
        if (length < 28 || length > rawPacket.size) return null
        val version = (rawPacket[0].toInt() ushr 4) and 0x0F

        val isIpv6: Boolean
        val ipHeaderLen: Int
        val totalIpLen: Int
        val protocol: Int
        val srcAddr: ByteArray
        val dstAddr: ByteArray

        when (version) {
            4 -> {
                isIpv6 = false
                ipHeaderLen = (rawPacket[0].toInt() and 0x0F) * 4
                if (ipHeaderLen < 20 || length < ipHeaderLen + 8) return null
                totalIpLen = readUInt16(rawPacket, 2).coerceAtMost(length)
                if (totalIpLen < ipHeaderLen + 8) return null
                protocol = rawPacket[9].toInt() and 0xFF
                if (protocol != 17) return null
                srcAddr = rawPacket.copyOfRange(12, 16)
                dstAddr = rawPacket.copyOfRange(16, 20)
            }
            6 -> {
                isIpv6 = true
                ipHeaderLen = 40
                if (length < ipHeaderLen + 8) return null
                val payloadLen = readUInt16(rawPacket, 4)
                totalIpLen = (ipHeaderLen + payloadLen).coerceAtMost(length)
                if (totalIpLen < ipHeaderLen + 8) return null
                protocol = rawPacket[6].toInt() and 0xFF
                if (protocol != 17) return null
                srcAddr = rawPacket.copyOfRange(8, 24)
                dstAddr = rawPacket.copyOfRange(24, 40)
            }
            else -> return null
        }

        val srcPort = readUInt16(rawPacket, ipHeaderLen)
        val dstPort = readUInt16(rawPacket, ipHeaderLen + 2)
        if (dstPort != DEFAULT_DNS_PORT) return null

        val udpLen = readUInt16(rawPacket, ipHeaderLen + 4)
        val udpPayloadStart = ipHeaderLen + 8
        val availableUdpPayload = (totalIpLen - udpPayloadStart).coerceAtMost(udpLen - 8)
        if (availableUdpPayload < 12) return null

        val dnsPayload = rawPacket.copyOfRange(udpPayloadStart, udpPayloadStart + availableUdpPayload)
        val header = parseDnsQuery(dnsPayload) ?: return null

        return ParsedDnsPacket(
            isIpv6 = isIpv6,
            srcAddress = srcAddr,
            dstAddress = dstAddr,
            srcPort = srcPort,
            dstPort = dstPort,
            dnsPayload = dnsPayload,
            transactionId = header.transactionId,
            flags = header.flags,
            queryDomain = header.qName,
            qType = header.qType,
            qClass = header.qClass,
            questionEndOffset = header.questionEndOffset
        )
    }

    fun parseIpTcpDnsPacket(rawPacket: ByteArray, length: Int = rawPacket.size): ParsedTcpPacket? =
        parseIpTcpPacket(rawPacket = rawPacket, length = length, dnsPortOnly = true)

    fun parseIpTcpPacket(
        rawPacket: ByteArray,
        length: Int = rawPacket.size,
        dnsPortOnly: Boolean = false
    ): ParsedTcpPacket? {
        if (length < 40 || length > rawPacket.size) return null
        val version = (rawPacket[0].toInt() ushr 4) and 0x0F

        val isIpv6: Boolean
        val ipHeaderLen: Int
        val totalIpLen: Int
        val protocol: Int
        val srcAddr: ByteArray
        val dstAddr: ByteArray

        when (version) {
            4 -> {
                isIpv6 = false
                ipHeaderLen = (rawPacket[0].toInt() and 0x0F) * 4
                if (ipHeaderLen < 20 || length < ipHeaderLen + 20) return null
                totalIpLen = readUInt16(rawPacket, 2).coerceAtMost(length)
                if (totalIpLen < ipHeaderLen + 20) return null
                protocol = rawPacket[9].toInt() and 0xFF
                if (protocol != 6) return null
                srcAddr = rawPacket.copyOfRange(12, 16)
                dstAddr = rawPacket.copyOfRange(16, 20)
            }
            6 -> {
                isIpv6 = true
                ipHeaderLen = 40
                if (length < ipHeaderLen + 20) return null
                val payloadLen = readUInt16(rawPacket, 4)
                totalIpLen = (ipHeaderLen + payloadLen).coerceAtMost(length)
                if (totalIpLen < ipHeaderLen + 20) return null
                protocol = rawPacket[6].toInt() and 0xFF
                if (protocol != 6) return null
                srcAddr = rawPacket.copyOfRange(8, 24)
                dstAddr = rawPacket.copyOfRange(24, 40)
            }
            else -> return null
        }

        val srcPort = readUInt16(rawPacket, ipHeaderLen)
        val dstPort = readUInt16(rawPacket, ipHeaderLen + 2)
        if (dnsPortOnly && dstPort != DEFAULT_DNS_PORT) return null

        val seqNumber = readUInt32(rawPacket, ipHeaderLen + 4)
        val ackNumber = readUInt32(rawPacket, ipHeaderLen + 8)
        val dataOffset = ((rawPacket[ipHeaderLen + 12].toInt() ushr 4) and 0x0F) * 4
        if (dataOffset < 20 || ipHeaderLen + dataOffset > totalIpLen) return null
        val flags = rawPacket[ipHeaderLen + 13].toInt() and 0x3F
        val payload = rawPacket.copyOfRange(ipHeaderLen + dataOffset, totalIpLen)

        return ParsedTcpPacket(
            isIpv6 = isIpv6,
            srcAddress = srcAddr,
            dstAddress = dstAddr,
            srcPort = srcPort,
            dstPort = dstPort,
            seqNumber = seqNumber,
            ackNumber = ackNumber,
            flags = flags,
            payload = payload
        )
    }

    data class DnsQuestion(
        val transactionId: Int,
        val flags: Int,
        val qName: String,
        val qType: Int,
        val qClass: Int,
        val questionEndOffset: Int
    )

    fun parseDnsQuery(dnsPayload: ByteArray): DnsQuestion? {
        if (dnsPayload.size < 12) return null
        val txId = readUInt16(dnsPayload, 0)
        val flags = readUInt16(dnsPayload, 2)
        val isResponse = (flags and 0x8000) != 0
        if (isResponse) return null
        val qdCount = readUInt16(dnsPayload, 4)
        if (qdCount < 1) return null

        val parsedName = readDnsName(dnsPayload, 12) ?: return null
        val qEnd = parsedName.nextOffset + 4
        if (qEnd > dnsPayload.size) return null

        val qType = readUInt16(dnsPayload, parsedName.nextOffset)
        val qClass = readUInt16(dnsPayload, parsedName.nextOffset + 2)
        val cleanDomain = parsedName.name.trim('.').lowercase(Locale.US)
        if (cleanDomain.isEmpty()) return null

        return DnsQuestion(
            transactionId = txId,
            flags = flags,
            qName = cleanDomain,
            qType = qType,
            qClass = qClass,
            questionEndOffset = qEnd
        )
    }

    /**
     * Synthesizes a fast local DNS block response with 1-second TTL:
     * - A (1): 0.0.0.0 (TTL=1s)
     * - AAAA (28): :: (TTL=1s)
     * - Other/HTTPS (65): NXDOMAIN (RCODE=3) so Chromium does not stall or upgrade via SVCB/ALPN
     */
    fun buildBlockedDnsPayload(request: ParsedDnsPacket, ttlSeconds: Long = 1L): ByteArray {
        val questionSection = request.dnsPayload.copyOfRange(12, request.questionEndOffset)
        return buildBlockedDnsPayload(
            transactionId = request.transactionId,
            flags = request.flags,
            qType = request.qType,
            qClass = request.qClass,
            questionSection = questionSection,
            ttlSeconds = ttlSeconds
        )
    }

    fun buildBlockedDnsPayload(
        transactionId: Int,
        flags: Int,
        qType: Int,
        qClass: Int,
        questionSection: ByteArray,
        ttlSeconds: Long = 1L
    ): ByteArray {
        val rdFlag = flags and 0x0100
        val clampedTtl = ttlSeconds.coerceIn(1L, 60L)

        return when (qType) {
            QTYPE_A -> {
                val out = ByteBuffer.allocate(12 + questionSection.size + 16)
                writeUInt16(out, transactionId)
                writeUInt16(out, 0x8180 or rdFlag) // QR=1, NOERROR, RA=1
                writeUInt16(out, 1) // QDCOUNT
                writeUInt16(out, 1) // ANCOUNT
                writeUInt16(out, 0) // NSCOUNT
                writeUInt16(out, 0) // ARCOUNT
                out.put(questionSection)
                // Answer RR pointing to QNAME at offset 12 (0xC00C)
                writeUInt16(out, 0xC00C)
                writeUInt16(out, QTYPE_A)
                writeUInt16(out, qClass)
                out.putInt(clampedTtl.toInt())
                writeUInt16(out, 4)
                out.put(byteArrayOf(0, 0, 0, 0))
                out.array()
            }
            QTYPE_AAAA -> {
                val out = ByteBuffer.allocate(12 + questionSection.size + 28)
                writeUInt16(out, transactionId)
                writeUInt16(out, 0x8180 or rdFlag) // QR=1, NOERROR, RA=1
                writeUInt16(out, 1)
                writeUInt16(out, 1)
                writeUInt16(out, 0)
                writeUInt16(out, 0)
                out.put(questionSection)
                writeUInt16(out, 0xC00C)
                writeUInt16(out, QTYPE_AAAA)
                writeUInt16(out, qClass)
                out.putInt(clampedTtl.toInt())
                writeUInt16(out, 16)
                out.put(ByteArray(16)) // ::
                out.array()
            }
            else -> {
                // NXDOMAIN (RCODE=3) stops HTTPS/SVCB QUIC upgrades cleanly without poisoning A/AAAA cache
                val out = ByteBuffer.allocate(12 + questionSection.size)
                writeUInt16(out, transactionId)
                writeUInt16(out, 0x8183 or rdFlag) // QR=1, RA=1, RCODE=3 (NXDOMAIN)
                writeUInt16(out, 1)
                writeUInt16(out, 0)
                writeUInt16(out, 0)
                writeUInt16(out, 0)
                out.put(questionSection)
                out.array()
            }
        }
    }

    /**
     * Synthesizes a compact RFC-compliant TC=1 (Truncated) UDP DNS header + question reply
     * whenever an upstream DNS response would exceed the TUN MTU, forcing the OS/browser resolver
     * to retry immediately over TCP port 53 rather than silently dropping oversized packets.
     */
    fun buildTruncatedDnsPayload(request: ParsedDnsPacket): ByteArray {
        val questionSection = request.dnsPayload.copyOfRange(12, request.questionEndOffset)
        return buildTruncatedDnsPayload(
            transactionId = request.transactionId,
            flags = request.flags,
            questionSection = questionSection
        )
    }

    fun buildTruncatedDnsPayload(
        transactionId: Int,
        flags: Int,
        questionSection: ByteArray
    ): ByteArray {
        val rdFlag = flags and 0x0100
        val out = ByteBuffer.allocate(12 + questionSection.size)
        writeUInt16(out, transactionId)
        writeUInt16(out, 0x8280 or rdFlag) // QR=1, TC=1 (0x0200), RA=1 (0x0080), RCODE=0
        writeUInt16(out, 1) // QDCOUNT
        writeUInt16(out, 0) // ANCOUNT
        writeUInt16(out, 0) // NSCOUNT
        writeUInt16(out, 0) // ARCOUNT
        out.put(questionSection)
        return out.array()
    }

    fun readDnsRcode(dnsPayload: ByteArray): Int {
        return if (dnsPayload.size >= 4) (dnsPayload[3].toInt() and 0x0F) else -1
    }

    /**
     * Rewrites upstream DNS Answer/Authority/Additional RR TTLs down to `maxTtlSeconds`
     * (excluding EDNS0 OPT pseudo-RR type 41) for watched domains during unlock passes so
     * OS/Chromium caches expire immediately when the pass ends.
     */
    fun clampAnswerTtls(dnsResponse: ByteArray, maxTtlSeconds: Long = 1L): ByteArray {
        if (dnsResponse.size < 12) return dnsResponse
        val copy = dnsResponse.copyOf()
        val qdCount = readUInt16(copy, 4)
        val totalRr = readUInt16(copy, 6) + readUInt16(copy, 8) + readUInt16(copy, 10)
        if (totalRr == 0) return copy

        var offset = 12
        for (q in 0 until qdCount) {
            val nameEnd = skipDnsName(copy, offset) ?: return copy
            offset = nameEnd + 4
            if (offset > copy.size) return copy
        }

        val cap = maxTtlSeconds.coerceAtLeast(1L)
        for (rr in 0 until totalRr) {
            val nameEnd = skipDnsName(copy, offset) ?: break
            if (nameEnd + 10 > copy.size) break
            val rrType = readUInt16(copy, nameEnd)
            val ttlOffset = nameEnd + 4
            val rdLength = readUInt16(copy, nameEnd + 8)

            if (rrType != RR_TYPE_OPT) {
                val existingTtl = readUInt32(copy, ttlOffset)
                if (existingTtl > cap) {
                    writeUInt32(copy, ttlOffset, cap)
                }
            }
            offset = nameEnd + 10 + rdLength
            if (offset > copy.size) break
        }
        return copy
    }

    fun buildUdpResponsePacket(request: ParsedDnsPacket, dnsResponsePayload: ByteArray): ByteArray {
        return if (request.isIpv6) {
            buildIpv6UdpPacket(
                srcAddr = request.dstAddress,
                dstAddr = request.srcAddress,
                srcPort = request.dstPort,
                dstPort = request.srcPort,
                payload = dnsResponsePayload
            )
        } else {
            buildIpv4UdpPacket(
                srcAddr = request.dstAddress,
                dstAddr = request.srcAddress,
                srcPort = request.dstPort,
                dstPort = request.srcPort,
                payload = dnsResponsePayload
            )
        }
    }

    fun buildIpv4UdpPacket(
        srcAddr: ByteArray,
        dstAddr: ByteArray,
        srcPort: Int,
        dstPort: Int,
        payload: ByteArray
    ): ByteArray {
        val ipHeaderLen = 20
        val udpLen = 8 + payload.size
        val totalLen = ipHeaderLen + udpLen
        val packet = ByteArray(totalLen)

        // IPv4 Header
        packet[0] = 0x45.toByte()
        packet[1] = 0x00
        writeUInt16(packet, 2, totalLen)
        writeUInt16(packet, 4, (System.nanoTime() and 0xFFFF).toInt())
        writeUInt16(packet, 6, 0x4000) // Don't Fragment
        packet[8] = 64 // TTL
        packet[9] = 17 // UDP
        // Checksum at 10..11 filled below
        System.arraycopy(srcAddr, 0, packet, 12, 4)
        System.arraycopy(dstAddr, 0, packet, 16, 4)
        val ipChecksum = computeIpv4Checksum(packet, 0, ipHeaderLen)
        writeUInt16(packet, 10, ipChecksum)

        // UDP Header
        writeUInt16(packet, ipHeaderLen, srcPort)
        writeUInt16(packet, ipHeaderLen + 2, dstPort)
        writeUInt16(packet, ipHeaderLen + 4, udpLen)
        System.arraycopy(payload, 0, packet, ipHeaderLen + 8, payload.size)

        val udpChecksum = computeUdpIpv4Checksum(srcAddr, dstAddr, packet, ipHeaderLen, udpLen)
        writeUInt16(packet, ipHeaderLen + 6, udpChecksum)
        return packet
    }

    fun buildIpv6UdpPacket(
        srcAddr: ByteArray,
        dstAddr: ByteArray,
        srcPort: Int,
        dstPort: Int,
        payload: ByteArray
    ): ByteArray {
        val ipHeaderLen = 40
        val udpLen = 8 + payload.size
        val totalLen = ipHeaderLen + udpLen
        val packet = ByteArray(totalLen)

        // IPv6 Header
        packet[0] = 0x60
        writeUInt16(packet, 4, udpLen)
        packet[6] = 17 // Next Header: UDP
        packet[7] = 64 // Hop Limit
        System.arraycopy(srcAddr, 0, packet, 8, 16)
        System.arraycopy(dstAddr, 0, packet, 24, 16)

        // UDP Header
        writeUInt16(packet, ipHeaderLen, srcPort)
        writeUInt16(packet, ipHeaderLen + 2, dstPort)
        writeUInt16(packet, ipHeaderLen + 4, udpLen)
        System.arraycopy(payload, 0, packet, ipHeaderLen + 8, payload.size)

        val udpChecksum = computeUdpIpv6Checksum(srcAddr, dstAddr, packet, ipHeaderLen, udpLen)
        writeUInt16(packet, ipHeaderLen + 6, udpChecksum)
        return packet
    }

    fun buildTcpResponsePacket(
        request: ParsedTcpPacket,
        seqNumber: Long,
        ackNumber: Long,
        flags: Int,
        payload: ByteArray = ByteArray(0)
    ): ByteArray {
        return if (request.isIpv6) {
            buildIpv6TcpPacket(
                srcAddr = request.dstAddress,
                dstAddr = request.srcAddress,
                srcPort = request.dstPort,
                dstPort = request.srcPort,
                seqNumber = seqNumber,
                ackNumber = ackNumber,
                flags = flags,
                payload = payload
            )
        } else {
            buildIpv4TcpPacket(
                srcAddr = request.dstAddress,
                dstAddr = request.srcAddress,
                srcPort = request.dstPort,
                dstPort = request.srcPort,
                seqNumber = seqNumber,
                ackNumber = ackNumber,
                flags = flags,
                payload = payload
            )
        }
    }

    fun buildIpv4TcpPacket(
        srcAddr: ByteArray,
        dstAddr: ByteArray,
        srcPort: Int,
        dstPort: Int,
        seqNumber: Long,
        ackNumber: Long,
        flags: Int,
        payload: ByteArray = ByteArray(0)
    ): ByteArray {
        val ipHeaderLen = 20
        val tcpHeaderLen = 20
        val tcpLen = tcpHeaderLen + payload.size
        val totalLen = ipHeaderLen + tcpLen
        val packet = ByteArray(totalLen)

        packet[0] = 0x45.toByte()
        packet[1] = 0x00
        writeUInt16(packet, 2, totalLen)
        writeUInt16(packet, 4, (System.nanoTime() and 0xFFFF).toInt())
        writeUInt16(packet, 6, 0x4000)
        packet[8] = 64
        packet[9] = 6 // TCP
        System.arraycopy(srcAddr, 0, packet, 12, 4)
        System.arraycopy(dstAddr, 0, packet, 16, 4)
        writeUInt16(packet, 10, computeIpv4Checksum(packet, 0, ipHeaderLen))

        writeTcpHeader(packet, ipHeaderLen, srcPort, dstPort, seqNumber, ackNumber, flags, payload)
        val tcpChecksum = computeTcpIpv4Checksum(srcAddr, dstAddr, packet, ipHeaderLen, tcpLen)
        writeUInt16(packet, ipHeaderLen + 16, tcpChecksum)
        return packet
    }

    fun buildIpv6TcpPacket(
        srcAddr: ByteArray,
        dstAddr: ByteArray,
        srcPort: Int,
        dstPort: Int,
        seqNumber: Long,
        ackNumber: Long,
        flags: Int,
        payload: ByteArray = ByteArray(0)
    ): ByteArray {
        val ipHeaderLen = 40
        val tcpHeaderLen = 20
        val tcpLen = tcpHeaderLen + payload.size
        val totalLen = ipHeaderLen + tcpLen
        val packet = ByteArray(totalLen)

        packet[0] = 0x60
        writeUInt16(packet, 4, tcpLen)
        packet[6] = 6 // Next Header: TCP
        packet[7] = 64
        System.arraycopy(srcAddr, 0, packet, 8, 16)
        System.arraycopy(dstAddr, 0, packet, 24, 16)

        writeTcpHeader(packet, ipHeaderLen, srcPort, dstPort, seqNumber, ackNumber, flags, payload)
        val tcpChecksum = computeTcpIpv6Checksum(srcAddr, dstAddr, packet, ipHeaderLen, tcpLen)
        writeUInt16(packet, ipHeaderLen + 16, tcpChecksum)
        return packet
    }

    private fun writeTcpHeader(
        packet: ByteArray,
        tcpOffset: Int,
        srcPort: Int,
        dstPort: Int,
        seqNumber: Long,
        ackNumber: Long,
        flags: Int,
        payload: ByteArray
    ) {
        writeUInt16(packet, tcpOffset, srcPort)
        writeUInt16(packet, tcpOffset + 2, dstPort)
        writeUInt32(packet, tcpOffset + 4, seqNumber)
        writeUInt32(packet, tcpOffset + 8, ackNumber)
        packet[tcpOffset + 12] = (5 shl 4).toByte() // 20-byte header
        packet[tcpOffset + 13] = (flags and 0x3F).toByte()
        writeUInt16(packet, tcpOffset + 14, 65535)
        if (payload.isNotEmpty()) {
            System.arraycopy(payload, 0, packet, tcpOffset + 20, payload.size)
        }
    }

    /**
     * Convenience helper for building synthetic IPv4/UDP DNS query packets in unit tests.
     */
    fun buildTestIpv4DnsQueryPacket(
        domain: String,
        qType: Int = QTYPE_A,
        txId: Int = 0x1234,
        srcIp: String = "10.111.222.1",
        dstIp: String = "10.111.222.2",
        srcPort: Int = 51515
    ): ByteArray {
        val labels = domain.trim('.').split('.')
        val nameLen = labels.sumOf { 1 + it.length } + 1
        val dns = ByteBuffer.allocate(12 + nameLen + 4)
        writeUInt16(dns, txId)
        writeUInt16(dns, 0x0100) // RD=1
        writeUInt16(dns, 1) // QDCOUNT
        writeUInt16(dns, 0)
        writeUInt16(dns, 0)
        writeUInt16(dns, 0)
        labels.forEach { label ->
            val bytes = label.toByteArray(Charsets.US_ASCII)
            dns.put(bytes.size.toByte())
            dns.put(bytes)
        }
        dns.put(0)
        writeUInt16(dns, qType)
        writeUInt16(dns, 1)

        val src = InetAddress.getByName(srcIp).address
        val dst = InetAddress.getByName(dstIp).address
        return buildIpv4UdpPacket(src, dst, srcPort, DEFAULT_DNS_PORT, dns.array())
    }

    private data class ParsedName(val name: String, val nextOffset: Int)

    private fun readDnsName(buf: ByteArray, startOffset: Int): ParsedName? {
        val sb = StringBuilder()
        var offset = startOffset
        var jumped = false
        var endOffset = -1
        var guard = 0

        while (offset < buf.size && guard < 128) {
            guard++
            val len = buf[offset].toInt() and 0xFF
            if (len == 0) {
                if (!jumped) endOffset = offset + 1
                return ParsedName(sb.toString(), if (jumped) endOffset else offset + 1)
            }
            if ((len and 0xC0) == 0xC0) {
                if (offset + 1 >= buf.size) return null
                if (!jumped) {
                    endOffset = offset + 2
                    jumped = true
                }
                val ptr = ((len and 0x3F) shl 8) or (buf[offset + 1].toInt() and 0xFF)
                if (ptr >= buf.size) return null
                offset = ptr
            } else {
                offset++
                if (offset + len > buf.size) return null
                if (sb.isNotEmpty()) sb.append('.')
                sb.append(String(buf, offset, len, Charsets.US_ASCII))
                offset += len
            }
        }
        return null
    }

    private fun skipDnsName(buf: ByteArray, startOffset: Int): Int? {
        var offset = startOffset
        var guard = 0
        while (offset < buf.size && guard < 128) {
            guard++
            val len = buf[offset].toInt() and 0xFF
            if (len == 0) return offset + 1
            if ((len and 0xC0) == 0xC0) {
                return if (offset + 1 < buf.size) offset + 2 else null
            }
            offset += 1 + len
        }
        return null
    }

    private fun computeIpv4Checksum(buf: ByteArray, offset: Int, length: Int): Int {
        var sum = 0L
        var i = offset
        while (i < offset + length) {
            if (i != offset + 10) {
                sum += readUInt16(buf, i).toLong()
            }
            i += 2
        }
        return finalizeChecksum(sum)
    }

    private fun computeUdpIpv4Checksum(
        srcAddr: ByteArray,
        dstAddr: ByteArray,
        buf: ByteArray,
        udpOffset: Int,
        udpLen: Int
    ): Int {
        var sum = 0L
        sum += readUInt16(srcAddr, 0).toLong() + readUInt16(srcAddr, 2).toLong()
        sum += readUInt16(dstAddr, 0).toLong() + readUInt16(dstAddr, 2).toLong()
        sum += 17L // protocol UDP
        sum += udpLen.toLong()
        sum += sumWords(buf, udpOffset, udpLen, skipChecksumOffset = udpOffset + 6)
        val c = finalizeChecksum(sum)
        return if (c == 0) 0xFFFF else c
    }

    private fun computeUdpIpv6Checksum(
        srcAddr: ByteArray,
        dstAddr: ByteArray,
        buf: ByteArray,
        udpOffset: Int,
        udpLen: Int
    ): Int {
        var sum = 0L
        for (i in 0 until 16 step 2) {
            sum += readUInt16(srcAddr, i).toLong()
            sum += readUInt16(dstAddr, i).toLong()
        }
        sum += udpLen.toLong()
        sum += 17L
        sum += sumWords(buf, udpOffset, udpLen, skipChecksumOffset = udpOffset + 6)
        val c = finalizeChecksum(sum)
        return if (c == 0) 0xFFFF else c
    }

    private fun computeTcpIpv4Checksum(
        srcAddr: ByteArray,
        dstAddr: ByteArray,
        buf: ByteArray,
        tcpOffset: Int,
        tcpLen: Int
    ): Int {
        var sum = 0L
        sum += readUInt16(srcAddr, 0).toLong() + readUInt16(srcAddr, 2).toLong()
        sum += readUInt16(dstAddr, 0).toLong() + readUInt16(dstAddr, 2).toLong()
        sum += 6L // protocol TCP
        sum += tcpLen.toLong()
        sum += sumWords(buf, tcpOffset, tcpLen, skipChecksumOffset = tcpOffset + 16)
        return finalizeChecksum(sum)
    }

    private fun computeTcpIpv6Checksum(
        srcAddr: ByteArray,
        dstAddr: ByteArray,
        buf: ByteArray,
        tcpOffset: Int,
        tcpLen: Int
    ): Int {
        var sum = 0L
        for (i in 0 until 16 step 2) {
            sum += readUInt16(srcAddr, i).toLong()
            sum += readUInt16(dstAddr, i).toLong()
        }
        sum += tcpLen.toLong()
        sum += 6L
        sum += sumWords(buf, tcpOffset, tcpLen, skipChecksumOffset = tcpOffset + 16)
        return finalizeChecksum(sum)
    }

    private fun sumWords(buf: ByteArray, offset: Int, length: Int, skipChecksumOffset: Int): Long {
        var sum = 0L
        var i = offset
        val end = offset + length
        while (i + 1 < end) {
            if (i != skipChecksumOffset) {
                sum += readUInt16(buf, i).toLong()
            }
            i += 2
        }
        if (i < end) {
            sum += ((buf[i].toInt() and 0xFF) shl 8).toLong()
        }
        return sum
    }

    private fun finalizeChecksum(rawSum: Long): Int {
        var sum = rawSum
        while ((sum ushr 16) != 0L) {
            sum = (sum and 0xFFFFL) + (sum ushr 16)
        }
        return sum.inv().toInt() and 0xFFFF
    }

    fun readUInt16(buf: ByteArray, offset: Int): Int {
        return ((buf[offset].toInt() and 0xFF) shl 8) or (buf[offset + 1].toInt() and 0xFF)
    }

    fun readUInt32(buf: ByteArray, offset: Int): Long {
        return ((buf[offset].toLong() and 0xFFL) shl 24) or
            ((buf[offset + 1].toLong() and 0xFFL) shl 16) or
            ((buf[offset + 2].toLong() and 0xFFL) shl 8) or
            (buf[offset + 3].toLong() and 0xFFL)
    }

    private fun writeUInt16(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = ((value ushr 8) and 0xFF).toByte()
        buf[offset + 1] = (value and 0xFF).toByte()
    }

    private fun writeUInt16(buf: ByteBuffer, value: Int) {
        buf.put(((value ushr 8) and 0xFF).toByte())
        buf.put((value and 0xFF).toByte())
    }

    private fun writeUInt32(buf: ByteArray, offset: Int, value: Long) {
        buf[offset] = ((value ushr 24) and 0xFF).toByte()
        buf[offset + 1] = ((value ushr 16) and 0xFF).toByte()
        buf[offset + 2] = ((value ushr 8) and 0xFF).toByte()
        buf[offset + 3] = (value and 0xFF).toByte()
    }
}
