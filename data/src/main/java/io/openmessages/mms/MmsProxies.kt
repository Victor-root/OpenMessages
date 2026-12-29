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
import android.net.Uri
import android.os.Build
import android.provider.Telephony.Carriers
import android.telephony.TelephonyManager
import androidx.core.content.getSystemService
import io.openmessages.util.note
import timber.log.Timber
import java.net.InetSocketAddress
import java.net.Proxy

/** The proxies a carrier may want MMS to go through */
internal object MmsProxies {
    private const val ASSET = "mms_proxies.txt"
    private const val DEFAULT_PORT = 80

    fun of(context: Context, subscriptionId: Int): List<Proxy> = settings(context, subscriptionId)
        .ifEmpty {
            known(context, subscriptionId).also {
                note { "mms: no proxy read from the phone's settings, ${it.size} known for the carrier" }
            }
        }
        // Left for the network the MMS goes through to look up: its name may be unknown to any other
        .map { (host, port) -> Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved(host, port)) }

    /** Those of the phone's settings, which apps can't read from Android 11 on */
    private fun settings(context: Context, subscriptionId: Int): List<Pair<String, Int>> {
        if (Build.VERSION.SDK_INT > Build.VERSION_CODES.Q) return emptyList()
        return try {
            context.contentResolver.query(
                Uri.withAppendedPath(Carriers.CONTENT_URI, "subId/$subscriptionId"),
                arrayOf(Carriers.TYPE, Carriers.MMSPROXY, Carriers.MMSPORT), null, null, null
            )?.use { cursor ->
                generateSequence { cursor.takeIf { it.moveToNext() } }
                    .filter { row -> row.getString(0).orEmpty().split(',').any { it.trim() == "mms" || it == "*" } }
                    .map { row -> row.getString(1).orEmpty().trim() to (port(row.getString(2))) }
                    .filter { (host, _) -> host.isNotEmpty() }
                    .distinct().toList()
            }.orEmpty()
        } catch (e: RuntimeException) {
            Timber.w(e, "mms: access points can't be read")
            emptyList()
        }
    }

    private fun port(told: String?) = told?.trim()?.toIntOrNull()?.takeIf { it in 1..65535 } ?: DEFAULT_PORT

    /** Those Android comes with for the carrier of the SIM */
    private fun known(context: Context, subscriptionId: Int): List<Pair<String, Int>> {
        val telephony = context.getSystemService<TelephonyManager>() ?: return emptyList()
        val line = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && subscriptionId >= 0 ->
                telephony.createForSubscriptionId(subscriptionId)
            else -> telephony
        }
        return context.assets.open(ASSET).bufferedReader().useLines { lines -> find(lines, line.simOperator.orEmpty()) }
    }

    /** Those of the [carrier], told by the codes of its country and network, in [lines] of the known ones */
    fun find(lines: Sequence<String>, carrier: String): List<Pair<String, Int>> = lines
        .firstOrNull { carrier.isNotEmpty() && it.startsWith("$carrier ") }
        ?.split(' ')?.drop(1)
        ?.map { it.substringBeforeLast(':') to it.substringAfterLast(':').toInt() }
        .orEmpty()
}
