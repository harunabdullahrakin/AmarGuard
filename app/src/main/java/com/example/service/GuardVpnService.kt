package com.example.service

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.MainActivity
import com.example.R
import com.example.SelfGuardApplication
import com.example.data.GuardDecisionEngine
import com.example.data.GuardEventType
import com.example.data.WebRuleType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer

class GuardVpnService : VpnService() {

    private var vpnInterface: ParcelFileDescriptor? = null
    private var workerThread: Thread? = null
    @Volatile
    private var running = false
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == ACTION_STOP) {
            stopVpn(updatePreference = true)
            stopSelf()
            return START_NOT_STICKY
        }

        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        val started = runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(), serviceType)
        }.isSuccess
        if (!started) {
            stopVpn(updatePreference = false)
            stopSelf()
            return START_NOT_STICKY
        }

        if (action == ACTION_RESTART) {
            stopVpn(updatePreference = false)
        }
        runCatching { startVpnLoop() }.onFailure {
            stopVpn(updatePreference = false)
            stopSelf()
        }
        return START_STICKY
    }

    private fun startVpnLoop() {
        if (running) return
        val snapshot = SelfGuardApplication.instance.repository.snapshot.value
        val builder = Builder()
            .setSession("AmarGuard DNS & IP Shield")
            .addAddress(VIRTUAL_TUN_IP, 32)
            .addDnsServer(VIRTUAL_DNS_IP)
            .addRoute(VIRTUAL_DNS_IP, 32)

        // Route explicitly blocked IPv4 addresses into the TUN blackhole
        snapshot.webRules
            .filter {
                it.isEnabled &&
                    it.ruleType == WebRuleType.IP_ADDRESS &&
                    GuardDecisionEngine.isSafeRoutableIpV4(it.pattern)
            }
            .map { it.pattern.trim() }
            .distinct()
            .forEach { ip ->
                runCatching { builder.addRoute(ip, 32) }
            }

        runCatching { builder.addDisallowedApplication(packageName) }

        vpnInterface = runCatching { builder.establish() }.getOrNull()
        if (vpnInterface == null) {
            stopSelf()
            return
        }

        running = true
        serviceScope.launch {
            SelfGuardApplication.instance.repository.setVpnFilterEnabled(true)
        }

        workerThread = Thread({
            runPacketLoop()
        }, "SelfGuardVpnLoop").apply { start() }
    }

    private fun runPacketLoop() {
        val fd = vpnInterface?.fileDescriptor ?: return
        val input = FileInputStream(fd)
        val output = FileOutputStream(fd)
        val packet = ByteArray(32767)

        while (running) {
            val length = runCatching { input.read(packet) }.getOrElse { -1 }
            if (length < 0) break
            if (length == 0) {
                Thread.sleep(10)
                continue
            }

            if (length < 20) continue
            val version = (packet[0].toInt() ushr 4) and 0x0F
            if (version != 4) continue

            val ihl = (packet[0].toInt() and 0x0F) * 4
            if (length < ihl) continue

            val protocol = packet[9].toInt() and 0xFF
            val destIp = "${packet[16].toInt() and 0xFF}.${packet[17].toInt() and 0xFF}.${packet[18].toInt() and 0xFF}.${packet[19].toInt() and 0xFF}"

            val snapshot = SelfGuardApplication.instance.repository.snapshot.value
            val nowMs = System.currentTimeMillis()
            val blockingActiveNow = GuardDecisionEngine.isBlockingActiveNow(snapshot.settings, nowMs)
            val matchedIp = if (blockingActiveNow) {
                GuardDecisionEngine.matchesBlockedIp(destIp, snapshot.webRules, nowMs)
            } else {
                null
            }
            if (matchedIp != null) {
                serviceScope.launch {
                    SelfGuardApplication.instance.repository.recordInfractionAndCheckLockdown(
                        eventType = GuardEventType.WEB_BLOCKED,
                        title = "Blocked IP Traffic",
                        detail = "Dropped connection to blocked IP $destIp"
                    )
                }
                continue
            }

            // Intercept UDP DNS packets sent to our virtual DNS server (port 53)
            if (protocol == 17 && length >= ihl + 8) {
                val destPort = ((packet[ihl + 2].toInt() and 0xFF) shl 8) or (packet[ihl + 3].toInt() and 0xFF)
                if (destPort == 53 && destIp == VIRTUAL_DNS_IP) {
                    val dnsOffset = ihl + 8
                    val dnsLength = length - dnsOffset
                    if (dnsLength > 12) {
                        val queriedDomain = extractDnsQueryName(packet, dnsOffset, dnsLength)
                        val matchedRule = if (blockingActiveNow) {
                            queriedDomain?.let {
                                GuardDecisionEngine.matchesBlockedHost(it, snapshot.webRules, nowMs)
                            }
                        } else {
                            null
                        }
                        val matchedExplicitAdult = if (blockingActiveNow &&
                            matchedRule == null &&
                            snapshot.settings.blockNudeContent &&
                            queriedDomain != null
                        ) {
                            GuardDecisionEngine.matchesExplicitAdultHost(queriedDomain)
                        } else {
                            null
                        }
                        val dnsResponse: ByteArray? = if (matchedRule != null || matchedExplicitAdult != null) {
                            val blockReason = matchedRule?.pattern ?: matchedExplicitAdult ?: "explicit content"
                            serviceScope.launch {
                                SelfGuardApplication.instance.repository.recordInfractionAndCheckLockdown(
                                    eventType = GuardEventType.WEB_BLOCKED,
                                    title = if (matchedExplicitAdult != null) "Blocked Explicit Site" else "Blocked Domain via DNS",
                                    detail = "Blocked DNS lookup for $queriedDomain ($blockReason)"
                                )
                            }
                            buildNxDomainResponse(packet, dnsOffset, dnsLength)
                        } else {
                            forwardDnsToUpstream(
                                buf = packet,
                                offset = dnsOffset,
                                length = dnsLength,
                                upstreamIps = snapshot.settings.dnsFilterProfile.resolveUpstreamChain()
                            )
                        }

                        if (dnsResponse != null) {
                            val replyPacket = buildIpv4UdpReplyPacket(
                                requestPacket = packet,
                                requestIhl = ihl,
                                payload = dnsResponse
                            )
                            synchronized(output) {
                                runCatching { output.write(replyPacket) }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun extractDnsQueryName(buf: ByteArray, offset: Int, length: Int): String? {
        var pos = offset + 12
        val end = offset + length
        val sb = StringBuilder()
        while (pos < end) {
            val labelLen = buf[pos].toInt() and 0xFF
            pos++
            if (labelLen == 0) break
            if (labelLen > 63 || pos + labelLen > end) return null
            if (sb.isNotEmpty()) sb.append('.')
            sb.append(String(buf, pos, labelLen, Charsets.US_ASCII))
            pos += labelLen
        }
        return sb.toString().lowercase().takeIf { it.isNotBlank() }
    }

    private fun buildNxDomainResponse(buf: ByteArray, offset: Int, length: Int): ByteArray {
        val resp = buf.copyOfRange(offset, offset + length)
        if (resp.size >= 4) {
            // QR=1 (response), preserve RD, RA=1, RCODE=3 (NXDOMAIN)
            resp[2] = ((resp[2].toInt() and 0x01) or 0x81).toByte()
            resp[3] = 0x83.toByte()
        }
        return resp
    }

    private fun forwardDnsToUpstream(
        buf: ByteArray,
        offset: Int,
        length: Int,
        upstreamIps: List<String>
    ): ByteArray? {
        val queryBytes = buf.copyOfRange(offset, offset + length)
        for (ip in upstreamIps) {
            val response = runCatching {
                DatagramSocket().use { socket ->
                    protect(socket)
                    socket.soTimeout = 1850
                    val upstream = InetAddress.getByName(ip)
                    socket.send(DatagramPacket(queryBytes, queryBytes.size, upstream, 53))
                    val recvBuf = ByteArray(2048)
                    val recvPacket = DatagramPacket(recvBuf, recvBuf.size)
                    socket.receive(recvPacket)
                    recvBuf.copyOfRange(0, recvPacket.length)
                }
            }.getOrNull()
            if (response != null && response.isNotEmpty()) {
                return response
            }
        }
        return null
    }

    private fun buildIpv4UdpReplyPacket(
        requestPacket: ByteArray,
        requestIhl: Int,
        payload: ByteArray
    ): ByteArray {
        val ipHeaderLen = 20
        val udpHeaderLen = 8
        val totalLen = ipHeaderLen + udpHeaderLen + payload.size
        val out = ByteArray(totalLen)

        // IPv4 header
        out[0] = 0x45.toByte()
        out[1] = 0x00
        out[2] = ((totalLen ushr 8) and 0xFF).toByte()
        out[3] = (totalLen and 0xFF).toByte()
        out[4] = requestPacket[4]
        out[5] = requestPacket[5]
        out[6] = 0x40
        out[7] = 0x00
        out[8] = 64
        out[9] = 17 // UDP
        // Swap src and dst IPs
        System.arraycopy(requestPacket, 16, out, 12, 4)
        System.arraycopy(requestPacket, 12, out, 16, 4)

        val ipChecksum = computeIpChecksum(out, ipHeaderLen)
        out[10] = ((ipChecksum ushr 8) and 0xFF).toByte()
        out[11] = (ipChecksum and 0xFF).toByte()

        // UDP header (swap ports)
        out[20] = requestPacket[requestIhl + 2]
        out[21] = requestPacket[requestIhl + 3]
        out[22] = requestPacket[requestIhl]
        out[23] = requestPacket[requestIhl + 1]
        val udpLen = udpHeaderLen + payload.size
        out[24] = ((udpLen ushr 8) and 0xFF).toByte()
        out[25] = (udpLen and 0xFF).toByte()
        out[26] = 0
        out[27] = 0

        System.arraycopy(payload, 0, out, 28, payload.size)

        // Compute UDP checksum
        val udpChecksum = computeUdpChecksum(out, 20, udpLen)
        out[26] = ((udpChecksum ushr 8) and 0xFF).toByte()
        out[27] = (udpChecksum and 0xFF).toByte()

        return out
    }

    private fun computeIpChecksum(buf: ByteArray, len: Int): Int {
        var sum = 0
        var i = 0
        while (i < len) {
            if (i != 10) {
                val word = ((buf[i].toInt() and 0xFF) shl 8) or (buf[i + 1].toInt() and 0xFF)
                sum += word
            }
            i += 2
        }
        while ((sum ushr 16) != 0) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        return sum.inv() and 0xFFFF
    }

    private fun computeUdpChecksum(packet: ByteArray, udpOffset: Int, udpLen: Int): Int {
        var sum = 0
        // Pseudo-header: src IP (12..15), dst IP (16..19), proto (17), udpLen
        for (i in 12 until 20 step 2) {
            sum += ((packet[i].toInt() and 0xFF) shl 8) or (packet[i + 1].toInt() and 0xFF)
        }
        sum += 17
        sum += udpLen

        var i = udpOffset
        val end = udpOffset + udpLen
        while (i + 1 < end) {
            if (i != udpOffset + 6) {
                sum += ((packet[i].toInt() and 0xFF) shl 8) or (packet[i + 1].toInt() and 0xFF)
            }
            i += 2
        }
        if (i < end) {
            sum += (packet[i].toInt() and 0xFF) shl 8
        }
        while ((sum ushr 16) != 0) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        val checksum = sum.inv() and 0xFFFF
        return if (checksum == 0) 0xFFFF else checksum
    }

    private fun buildNotification(): Notification {
        val profile = runCatching {
            SelfGuardApplication.instance.repository.snapshot.value.settings.dnsFilterProfile.label
        }.getOrDefault("CleanBrowsing Family")
        val intent = Intent(this, MainActivity::class.java)
        val pending = PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, SelfGuardApplication.CHANNEL_GUARD_STATUS)
            .setSmallIcon(R.drawable.ic_stat_shield)
            .setContentTitle("AmarGuard DNS & IP Shield")
            .setContentText("Active filter: $profile")
            .setOngoing(true)
            .setContentIntent(pending)
            .build()
    }

    private fun stopVpn(updatePreference: Boolean) {
        running = false
        workerThread?.interrupt()
        workerThread = null
        runCatching { vpnInterface?.close() }
        vpnInterface = null
        if (updatePreference) {
            serviceScope.launch {
                SelfGuardApplication.instance.repository.setVpnFilterEnabled(false)
            }
        }
    }

    override fun onDestroy() {
        stopVpn(updatePreference = false)
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val NOTIFICATION_ID = 2002
        private const val VIRTUAL_TUN_IP = "10.10.10.2"
        private const val VIRTUAL_DNS_IP = "10.10.10.10"
        const val ACTION_START = "com.example.action.VPN_START"
        const val ACTION_RESTART = "com.example.action.VPN_RESTART"
        const val ACTION_STOP = "com.example.action.VPN_STOP"

        fun start(context: Context) {
            val intent = Intent(context, GuardVpnService::class.java).apply { action = ACTION_START }
            runCatching {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun restart(context: Context) {
            val intent = Intent(context, GuardVpnService::class.java).apply { action = ACTION_RESTART }
            runCatching {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, GuardVpnService::class.java).apply { action = ACTION_STOP }
            runCatching { context.startService(intent) }
        }
    }
}
