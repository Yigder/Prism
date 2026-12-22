package com.prism.music.data.podcast

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * How a list's import is going, or went. [failed] names the shows that couldn't be added; [overLimit] counts those left
 * out because [RssPodcasts.MAX_SHOWS] was reached.
 */
data class OpmlProgress(
    val total: Int,
    val done: Int = 0,
    val added: Int = 0,
    val already: Int = 0,
    val failed: List<String> = emptyList(),
    val overLimit: Int = 0,
    val finished: Boolean = false,
    val cancelled: Boolean = false,
)

/**
 * Adds a subscription list's shows one after another, each through [RssPodcasts.add] as if its address had been pasted.
 * It runs in [scope], not the page's: leaving the page doesn't stop it, and coming back shows where it is. A show already
 * here is left as it is; one feed that fails doesn't stop the rest; [cancel] keeps what was added before it.
 */
class OpmlImport(private val store: () -> RssPodcasts, private val scope: CoroutineScope) {
    private val _progress = MutableStateFlow<OpmlProgress?>(null)

    /** Null when there's nothing to show. */
    val progress: StateFlow<OpmlProgress?> = _progress

    private var job: Job? = null

    /** Does nothing while another list is being imported. */
    @Synchronized
    fun start(feeds: List<OpmlFeed>) {
        if (job?.isActive == true) return
        var now = OpmlProgress(total = feeds.size)
        _progress.value = now
        job = scope.launch(Dispatchers.IO) {
            val podcasts = store()
            // The same show written two ways (http and https) is one.
            val seen = HashSet<String>()
            for (feed in feeds) {
                ensureActive()
                now = try {
                    val id = RssPodcasts.showId(RssGuard.feedAddress(feed.address))
                    when {
                        !seen.add(id) -> now
                        podcasts.show(id) != null -> now.copy(already = now.already + 1)
                        else -> {
                            podcasts.add(feed.address)
                            now.copy(added = now.added + 1)
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Whatever one feed does (RssException, a full disk), the rest go on.
                    if ((e as? RssException)?.problem == RssProblem.TOO_MANY_SHOWS) now.copy(overLimit = now.overLimit + 1)
                    else now.copy(failed = now.failed + nameOf(feed))
                }
                now = now.copy(done = now.done + 1)
                publish(now)
            }
            publish(now.copy(finished = true))
        }
    }

    /** Once cancelled, the job shows nothing more (a feed it was still reading is dropped, not added). */
    @Synchronized
    private fun CoroutineScope.publish(p: OpmlProgress) {
        if (coroutineContext[Job]?.isCancelled != true) _progress.value = p
    }

    @Synchronized
    fun cancel() {
        val running = job ?: return
        if (!running.isActive) return
        running.cancel()
        _progress.value = _progress.value?.copy(finished = true, cancelled = true)
    }

    /** The result has been read. */
    @Synchronized
    fun dismiss() {
        if (_progress.value?.finished == true) _progress.value = null
    }

    /** The list's title for it, else its host: never the address itself, which can hold a private key. */
    private fun nameOf(feed: OpmlFeed): String = feed.title
        ?: feed.address.substringAfter("://").substringBefore('/').substringBefore('?').substringAfterLast('@').take(100)
}
