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
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET
import android.net.NetworkCapabilities.NET_CAPABILITY_MMS
import android.net.NetworkCapabilities.TRANSPORT_CELLULAR
import android.net.NetworkRequest
import android.net.TelephonyNetworkSpecifier
import android.os.Build
import androidx.core.content.getSystemService
import io.openmessages.util.note
import timber.log.Timber
import java.io.Closeable
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** The networks an MMS of [subscriptionId] may travel on. Those asked for stay up until this is closed. */
internal class MmsNetworks(context: Context, private val subscriptionId: Int) : Closeable {

    private val connectivity = checkNotNull(context.getSystemService<ConnectivityManager>())
    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    private val available = LinkedHashMap<Network, NetworkCapabilities>()

    private val callbacks = mutableListOf<ConnectivityManager.NetworkCallback>()

    init {
        watch { callback -> connectivity.registerNetworkCallback(request(NET_CAPABILITY_MMS).build(), callback) }
    }

    /** The one Android brought up for the MMS, null when there is none after [timeoutMs] */
    fun broughtUp(timeoutMs: Long): Pair<Network, NetworkCapabilities>? =
        await(timeoutMs) { _, capabilities -> capabilities.hasCapability(NET_CAPABILITY_MMS) }

    /**
     * One of the mobile networks but [tried], whether the phone is on Wi-Fi or not, null when none came
     * up in [timeoutMs].
     */
    fun askForMobile(tried: Network?, timeoutMs: Long): Network? {
        // Many carriers have the internet and the MMS on a single network, others on two
        listOf(NET_CAPABILITY_MMS, NET_CAPABILITY_INTERNET).forEach { capability ->
            watch { callback -> connectivity.requestNetwork(request(capability).onMobile().build(), callback) }
        }
        fun mobile(network: Network, capabilities: NetworkCapabilities) =
            network != tried && capabilities.hasTransport(TRANSPORT_CELLULAR)
        val found = await(timeoutMs) { network, its -> mobile(network, its) && its.hasCapability(NET_CAPABILITY_MMS) }
        val network = (found ?: await(0, ::mobile))?.first
        note { "mms: mobile network asked for, got ${network != null}, with mms ${found != null}" }
        return network
    }

    override fun close() = callbacks.forEach(connectivity::unregisterNetworkCallback)

    private fun request(capability: Int) = NetworkRequest.Builder().addCapability(capability)

    private fun NetworkRequest.Builder.onMobile() = apply {
        addTransportType(TRANSPORT_CELLULAR)
        if (subscriptionId >= 0) when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> setNetworkSpecifier(
                TelephonyNetworkSpecifier.Builder().setSubscriptionId(subscriptionId).build()
            )
            else -> @Suppress("DEPRECATION") setNetworkSpecifier(subscriptionId.toString())
        }
    }

    private fun watch(register: (ConnectivityManager.NetworkCallback) -> Unit) {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                // Android 8 and later tell the capabilities right after, by themselves
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                    connectivity.getNetworkCapabilities(network)?.let { onCapabilitiesChanged(network, it) }
                }
            }

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = lock.withLock {
                available[network] = capabilities
                changed.signalAll()
            }

            override fun onLost(network: Network) = lock.withLock<Unit> { available.remove(network) }
        }
        try {
            register(callback)
            callbacks += callback
        } catch (e: SecurityException) {
            // Android 6.0, which 6.0.1 mended, wants a permission apps can't have
            Timber.w(e, "mms: no network can be asked for")
        }
    }

    private fun await(
        timeoutMs: Long, wanted: (Network, NetworkCapabilities) -> Boolean
    ): Pair<Network, NetworkCapabilities>? = lock.withLock {
        fun found() = available.entries.firstOrNull { wanted(it.key, it.value) }?.toPair()

        var left = TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        var network = found()
        while (network == null && left > 0) {
            left = changed.awaitNanos(left)
            network = found()
        }
        network
    }
}
