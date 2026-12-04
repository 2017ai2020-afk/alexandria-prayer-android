package eg.alexandria.prayerlite

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL

/**
 * Fetches exact internet UTC time from time.google.com (UDP SNTP port 123)
 * with HTTPS Date header fallback, anchored to SystemClock.elapsedRealtime()
 * and BOOT_COUNT so neither wrong phone clocks nor reboots can skew triggers.
 */
object SntpSync {
    private const val PREFS = "alex_time_prefs"
    private const val KEY_ANCHOR_UTC = "anchor_utc_ms"
    private const val KEY_ANCHOR_ELAPSED = "anchor_elapsed_ms"
    private const val KEY_BOOT_COUNT = "anchor_boot_count"

    private fun currentBootCount(context: Context): Int =
        runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
        }.getOrDefault(-1)

    fun clearAnchor(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove(KEY_ANCHOR_ELAPSED)
            .apply()
    }

    fun syncNow(context: Context): Long {
        val utcMs = queryBestAtomicNtp() ?: queryGoogleHttpDate() ?: System.currentTimeMillis()
        val elapsed = SystemClock.elapsedRealtime()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(KEY_ANCHOR_UTC, utcMs)
            .putLong(KEY_ANCHOR_ELAPSED, elapsed)
            .putInt(KEY_BOOT_COUNT, currentBootCount(context))
            .apply()
        return utcMs
    }

    fun exactInternetNowMs(context: Context): Long {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val anchorUtc = prefs.getLong(KEY_ANCHOR_UTC, 0L)
        val anchorElapsed = prefs.getLong(KEY_ANCHOR_ELAPSED, -1L)
        val savedBoot = prefs.getInt(KEY_BOOT_COUNT, -1)
        val nowBoot = currentBootCount(context)
        if (anchorUtc == 0L || anchorElapsed < 0L || (savedBoot != -1 && nowBoot != savedBoot)) {
            return System.currentTimeMillis()
        }
        val delta = SystemClock.elapsedRealtime() - anchorElapsed
        return if (delta >= 0L) anchorUtc + delta else System.currentTimeMillis()
    }

    private data class NtpSample(val utcMs: Long, val stratum: Int, val rttMs: Long)

    private fun queryBestAtomicNtp(): Long? {
        val hosts = listOf("time.nist.gov", "time.cloudflare.com", "time.google.com")
        val samples = hosts.mapNotNull { queryNtpHost(it) }
        if (samples.isEmpty()) return null
        val best = samples.sortedWith(
            compareBy<NtpSample> { if (it.stratum == 1 && it.rttMs < 350L) 0 else 1 }
                .thenBy { it.rttMs }
        ).first()
        return best.utcMs
    }

    private fun queryNtpHost(host: String): NtpSample? = runCatching {
        val buf = ByteArray(48)
        buf[0] = 0x23 // LI=0, VN=4, Mode=3 (Client)
        DatagramSocket().use { socket ->
            socket.soTimeout = 1800
            val address = InetAddress.getByName(host)
            val t1Elapsed = SystemClock.elapsedRealtime()
            val t1Wall = System.currentTimeMillis()
            socket.send(DatagramPacket(buf, buf.size, address, 123))
            socket.receive(DatagramPacket(buf, buf.size))
            val rtt = SystemClock.elapsedRealtime() - t1Elapsed
            val stratum = buf[1].toInt() and 0xFF
            if (stratum !in 1..15) return@runCatching null
            val t2 = readNtpMs(buf, 32)
            val t3 = readNtpMs(buf, 40)
            val t4Wall = t1Wall + rtt
            val offset = ((t2 - t1Wall) + (t3 - t4Wall)) / 2L
            NtpSample(t4Wall + offset, stratum, rtt)
        }
    }.getOrNull()

    private fun readNtpMs(buf: ByteArray, offset: Int): Long {
        val sec = read32(buf, offset) - 2208988800L
        val frac = read32(buf, offset + 4)
        return sec * 1000L + (frac * 1000L) / 0x100000000L
    }

    private fun queryGoogleHttpDate(): Long? = runCatching {
        val conn = (URL("https://www.google.com/generate_204").openConnection() as HttpURLConnection).apply {
            requestMethod = "HEAD"
            connectTimeout = 2500
            readTimeout = 2500
        }
        val t0 = SystemClock.elapsedRealtime()
        conn.connect()
        val rtt = SystemClock.elapsedRealtime() - t0
        val date = conn.date
        conn.disconnect()
        if (date > 0L) date + rtt / 2L else null
    }.getOrNull()

    private fun read32(b: ByteArray, offset: Int): Long {
        return ((b[offset].toLong() and 0xFF) shl 24) or
            ((b[offset + 1].toLong() and 0xFF) shl 16) or
            ((b[offset + 2].toLong() and 0xFF) shl 8) or
            (b[offset + 3].toLong() and 0xFF)
    }
}
