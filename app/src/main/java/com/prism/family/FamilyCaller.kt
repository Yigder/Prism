package com.prism.family

import android.content.Context
import android.content.Intent
import android.os.Bundle
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** The other Prism apps on the phone, and asking them. The app's manifest needs `<queries>` for [FamilyDoor.ACTION]. */
object FamilyCaller {
    /** The other family apps with a door, by package name. An app that only says it is family isn't listed. */
    fun others(context: Context): List<String> = runCatching {
        context.packageManager.queryIntentContentProviders(Intent(FamilyDoor.ACTION), 0)
            .mapNotNull { it.providerInfo }
            .filter { it.packageName != context.packageName && it.exported && FamilyDoor.authority(it.packageName) in it.authority.split(';') }
            .map { it.packageName }.distinct()
            .filter { FamilyCard.isFamily(context, it) }
    }.getOrDefault(emptyList())

    private val threads = Executors.newCachedThreadPool { r -> Thread(r, "family").apply { isDaemon = true } }
    /** When each question still open was asked, by app. An app with one older than the patience isn't asked again until it answers. */
    private val open = HashMap<String, MutableList<Long>>()
    /** The most questions open to one app, so a hung one can't hold more threads than this. */
    private const val MOST_OPEN = 8

    private fun begin(pkg: String): Long? = synchronized(open) {
        val now = System.nanoTime()
        val asked = open.getOrPut(pkg) { mutableListOf() }
        if (asked.size >= MOST_OPEN || asked.any { now - it > TimeUnit.MILLISECONDS.toNanos(FamilyDoor.PATIENCE_MS) }) null
        else now.also { asked += it }
    }

    private fun end(pkg: String, asked: Long) = synchronized(open) {
        open[pkg]?.let { it.remove(asked); if (it.isEmpty()) open.remove(pkg) }
        Unit
    }

    /**
     * What [pkg] answers to [method], or null when it takes longer than [FamilyDoor.PATIENCE_MS], fails, or has no
     * answer. Several can be asked at once ([MOST_OPEN]). Not for the main thread. The connection is an unstable one: should
     * the other app crash, this one doesn't.
     */
    fun ask(context: Context, pkg: String, method: String, arg: String? = null): Bundle? {
        if (!FamilyCard.isFamily(context, pkg)) return null
        val asked = begin(pkg) ?: return null
        val app = context.applicationContext
        val answer = threads.submit<Bundle?> {
            try {
                app.contentResolver.acquireUnstableContentProviderClient(FamilyDoor.authority(pkg))?.use { it.call(method, arg, null) }
            } catch (_: Exception) {
                null
            } finally {
                end(pkg, asked)
            }
        }
        return runCatching { answer.get(FamilyDoor.PATIENCE_MS, TimeUnit.MILLISECONDS) }.getOrNull()
    }
}
