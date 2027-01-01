package io.openmessages.blocking

import io.openmessages.util.Preferences
import io.openmessages.util.note
import io.reactivex.rxjava3.core.Completable
import io.reactivex.rxjava3.core.Single
import io.reactivex.rxjava3.schedulers.Schedulers
import timber.log.Timber
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Combines every active blocking source into a single decision.
 *
 * Sources are additive (OR): a message is blocked if any active source says so. The user's
 * manual blocklist is always active; and at most one external app (Call Control / Should I Answer? /
 * Call Blocker) can be added on top.
 */
@Singleton
class BlockingManager @Inject constructor(
    private val prefs: Preferences,
    private val builtInBlockingClient: BuiltInBlockingClient,
    private val callBlockerBlockingClient: CallBlockerBlockingClient,
    private val callControlBlockingClient: CallControlBlockingClient,
    private val shouldIAnswerBlockingClient: ShouldIAnswerBlockingClient
) : BlockingClient {

    private companion object {
        const val ANSWER_TIMEOUT_SECONDS = 5L
    }

    /** The external app the user delegates to, if any (single choice, additive on top of internal). */
    private fun externalApp(): BlockingClient? = when (prefs.blockingManager.get()) {
        Preferences.BLOCKING_MANAGER_CB -> callBlockerBlockingClient
        Preferences.BLOCKING_MANAGER_SIA -> shouldIAnswerBlockingClient
        Preferences.BLOCKING_MANAGER_CC -> callControlBlockingClient
        else -> null
    }

    /** Automatic address-based sources (everything except the always-on manual blocklist). */
    private fun autoSources(): List<BlockingClient> {
        val sources = mutableListOf<BlockingClient>()
        externalApp()?.let { sources.add(it) }
        return sources
    }

    // We can always block via the manual blocklist, so blocking never needs an external permission.
    override fun isAvailable(): Boolean = true

    override fun getClientCapability() = BlockingClient.Capability.BLOCK_WITHOUT_PERMISSION

    override fun shouldBlock(address: String): Single<BlockingClient.Action> =
        combine(address) { client -> client.shouldBlock(address) }

    override fun isBlacklisted(address: String): Single<BlockingClient.Action> =
        combine(address) { client -> client.isBlacklisted(address) }

    private fun combine(
        address: String,
        query: (BlockingClient) -> Single<BlockingClient.Action>
    ): Single<BlockingClient.Action> = Single.fromCallable {
        // The manual blocklist wins over everything.
        val manual = query(builtInBlockingClient).blockingGet()
        if (manual is BlockingClient.Action.Block) {
            note { "sender on the manual blocklist" }
            return@fromCallable manual
        }

        autoSources()
            .map { client ->
                // The message waits for the other app's answer: one that is broken, or never
                // answers, must not keep it from being shown
                query(client)
                    .subscribeOn(Schedulers.io())
                    .timeout(ANSWER_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                    .onErrorReturn { error ->
                        Timber.w(error, "no answer from the other blocking app")
                        BlockingClient.Action.DoNothing
                    }
                    .blockingGet()
            }
            .firstOrNull { it is BlockingClient.Action.Block }
            ?.also { note { "sender blocked by the other blocking app, kind ${prefs.blockingManager.get()}" } }
            ?: BlockingClient.Action.Unblock
    }

    override fun block(addresses: List<String>): Completable {
        note { "blocking ${addresses.size} numbers, blocking app setting ${prefs.blockingManager.get()}" }
        // Blocking always lands in the manual blocklist.
        val operations = mutableListOf(builtInBlockingClient.block(addresses))
        // Best-effort sync to an external app that supports pushing numbers (not Should I Answer?).
        externalApp()
            ?.takeIf { it.getClientCapability() != BlockingClient.Capability.CANT_BLOCK }
            ?.let { operations.add(it.block(addresses)) }
        return Completable.merge(operations)
    }

    override fun unblock(addresses: List<String>): Completable {
        note { "unblocking ${addresses.size} numbers, blocking app setting ${prefs.blockingManager.get()}" }
        val operations = mutableListOf(builtInBlockingClient.unblock(addresses))
        externalApp()
            ?.takeIf { it.getClientCapability() != BlockingClient.Capability.CANT_BLOCK }
            ?.let { operations.add(it.unblock(addresses)) }
        return Completable.merge(operations)
    }

    override fun openSettings() {
        externalApp()?.openSettings()
    }

}
