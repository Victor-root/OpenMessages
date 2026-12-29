/*
 * Copyright (C) 2026
 *
 * This file is part of Open Messages.
 *
 * Open Messages is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Open Messages is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with Open Messages.  If not, see <http://www.gnu.org/licenses/>.
 */
package io.openmessages.mms

import android.content.Context
import android.net.Network
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.telephony.SmsManager
import android.telephony.TelephonyManager
import androidx.annotation.RequiresApi
import androidx.core.content.getSystemService
import com.klinker.android.send_message.SmsManagerFactory
import com.klinker.android.send_message.Utils
import io.openmessages.util.kb
import io.openmessages.util.note
import io.openmessages.worker.ReceiveMmsWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.net.Socket
import java.net.SocketAddress
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory

/**
 * Fetches an MMS from the carrier without Android, for when Android does not manage to.
 *
 * One case is Wi-Fi calling: some phones then have the MMS travel in the tunnel of the calls, where the
 * full-size packets of a download may get lost.
 */
internal class DirectMmsDownload(
    private val context: Context,
    private val notificationUri: Uri,
    private val location: String,
    private val subscriptionId: Int
) {
    /** Fetches the MMS and has it taken in, false when it could not be fetched either. */
    suspend fun run(): Boolean = withContext(Dispatchers.IO) {
        val file = MmsNetworks(context, subscriptionId).use(::fetch) ?: run {
            note { "mms: $notificationUri could not be fetched without Android either" }
            return@withContext false
        }
        ReceiveMmsWorker.start(context, notificationUri, location, file.path, subscriptionId)
        true
    }

    private fun fetch(networks: MmsNetworks): File? {
        val broughtUp = networks.broughtUp(BROUGHT_UP_WAIT_MS)?.first
        note { "mms: fetching $notificationUri without Android, network brought up by it ${broughtUp != null}" }
        broughtUp?.let { from(it, "the network Android uses") }?.let { return it }

        val mobile = networks.askForMobile(tried = broughtUp, MOBILE_WAIT_MS)
        if (mobile == null) note { "mms: no other network to fetch it from" }
        return mobile?.let { from(it, "the mobile network") }
    }

    private fun from(network: Network, name: String): File? =
        (listOf(Proxy.NO_PROXY) + MmsProxies.of(context, subscriptionId))
            .firstNotNullOfOrNull { proxy -> from(network, name, proxy) }

    private fun from(network: Network, name: String, proxy: Proxy): File? = try {
        val pdu = download(network, proxy)
        if (!pdu.isMms()) {
            note { "mms: the answer of ${kb(pdu.size)} is not an mms" }
            throw IOException("not an mms")
        }
        note { "mms: ${kb(pdu.size)} fetched from $name, proxy ${proxy.type()}" }
        File(context.cacheDir, "download.${UUID.randomUUID()}.dat").apply { writeBytes(pdu) }
    } catch (e: Exception) {
        // Not only of the network: an address may be no address, a header may hold what none can
        Timber.w(e, "mms: not fetched from $name, proxy ${proxy.type()}")
        null
    }

    private fun download(network: Network, proxy: Proxy): ByteArray {
        val client = OkHttpClient.Builder()
            .socketFactory(SmallPackets(network))
            .dns { host -> network.getAllByName(host).toList() }
            .proxy(proxy)
            .connectTimeout(CONNECT_TIMEOUT_S, TimeUnit.SECONDS)
            .readTimeout(READ_TIMEOUT_S, TimeUnit.SECONDS)
            .callTimeout(CALL_TIMEOUT_S, TimeUnit.SECONDS)
            .build()
        val request = Request.Builder().url(location)
        headers().forEach { (name, value) -> request.header(name, value) }

        return client.newCall(request.build()).execute().use { response ->
            note { "mms: the server answered HTTP ${response.code}" }
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            response.body.source().run {
                if (request(MAX_BYTES + 1)) {
                    note { "mms: the answer is larger than ${kb(MAX_BYTES)}, too long for an mms" }
                    throw IOException("too long for an mms")
                }
                readByteArray()
            }
        }
    }

    /** What Android itself sends with such a request, some carriers refusing it otherwise */
    private fun headers(): Map<String, String> {
        val config = SmsManagerFactory.createSmsManager(context, subscriptionId).carrierConfigValues ?: Bundle.EMPTY
        fun told(name: String) = config.getString(name)?.takeIf(String::isNotEmpty)
        val telephony = context.getSystemService<TelephonyManager>()

        return buildMap {
            put("Accept", "*/*, application/vnd.wap.mms-message, application/vnd.wap.sic")
            put("Accept-Language", Locale.getDefault().toLanguageTag())
            put("Connection", "close")
            (told(SmsManager.MMS_CONFIG_USER_AGENT) ?: telephony?.mmsUserAgent)?.let { put("User-Agent", it) }
            (told(SmsManager.MMS_CONFIG_UA_PROF_URL) ?: telephony?.mmsUAProfUrl)?.takeIf(String::isNotEmpty)
                ?.let { put(told(SmsManager.MMS_CONFIG_UA_PROF_TAG_NAME) ?: "x-wap-profile", it) }
            told(SmsManager.MMS_CONFIG_HTTP_PARAMS)?.let { putAll(carrierHeaders(it) { ownNumber() }) }
        }
    }

    private fun ownNumber() = Utils.getMyPhoneNumberFromSubscription(context, subscriptionId).orEmpty()

    /** Sockets of [network] that have the other side send small packets, which fit in any tunnel */
    private class SmallPackets(private val network: Network) : SocketFactory() {
        override fun createSocket(): Socket = object : Socket() {
            // Kept as long as the socket: up to Android 9, closing it closes the socket
            private var descriptor: ParcelFileDescriptor? = null

            override fun connect(endpoint: SocketAddress?, timeout: Int) {
                network.bindSocket(this)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) askForSmallPackets()
                super.connect(endpoint, timeout)
            }

            @RequiresApi(Build.VERSION_CODES.O)
            private fun askForSmallPackets() = try {
                val socket = ParcelFileDescriptor.fromSocket(this).also { descriptor = it }
                Os.setsockoptInt(socket.fileDescriptor, OsConstants.IPPROTO_TCP, TCP_MAXSEG, PACKET_BYTES)
            } catch (e: ErrnoException) {
                Timber.w(e, "mms: packets of the usual size")
            }

            override fun close() {
                super.close()
                descriptor?.close()
            }
        }

        override fun createSocket(host: String?, port: Int) = throw UnsupportedOperationException()
        override fun createSocket(host: String?, port: Int, localHost: InetAddress?, localPort: Int) =
            throw UnsupportedOperationException()
        override fun createSocket(host: InetAddress?, port: Int) = throw UnsupportedOperationException()
        override fun createSocket(address: InetAddress?, port: Int, localAddress: InetAddress?, localPort: Int) =
            throw UnsupportedOperationException()
    }

    private companion object {
        const val BROUGHT_UP_WAIT_MS = 2_000L
        const val MOBILE_WAIT_MS = 12_000L

        const val CONNECT_TIMEOUT_S = 5L
        const val READ_TIMEOUT_S = 10L
        const val CALL_TIMEOUT_S = 120L

        // Carriers stop at a few megabytes
        const val MAX_BYTES = 10L * 1024 * 1024

        // Of the kernel, for want of a name in Android
        const val TCP_MAXSEG = 2

        // The smallest a network may carry with IPv6 is 1280, headers included
        const val PACKET_BYTES = 1200
    }
}

/**
 * Whether this may be a downloaded MMS, not a page a carrier or the network answered with in its place:
 * an MMS starts with the code of a header, which has its high bit set, as no text has.
 */
internal fun ByteArray.isMms() = isNotEmpty() && this[0] < 0

/**
 * The headers [params] asks for, written as "name: value|name: value" with ##LINE1## where the number of
 * the phone goes. One that wants something else apps can't know is left out.
 */
internal fun carrierHeaders(params: String, number: () -> String): Map<String, String> =
    params.split('|').mapNotNull { param ->
        val name = param.substringBefore(':').trim()
        val value = param.substringAfter(':', "").trim()
        val filled = when {
            "##" !in value -> value
            else -> number().filter(Char::isDigit).takeIf(String::isNotEmpty)?.let { digits ->
                value.replace("##LINE1##", digits)
                    // Only carriers of North America use it, where numbers have ten digits
                    .replace("##LINE1NOCOUNTRYCODE##", digits.takeLast(10))
            }.orEmpty()
        }
        (name to filled).takeIf { name.isNotEmpty() && filled.isNotEmpty() && "##" !in filled }
    }.toMap()
