package com.wanderwildwood.kirinuki.model

import android.os.Parcelable
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.wanderwildwood.kirinuki.model.gofeed.KirinukiGoItem
import com.wanderwildwood.kirinuki.model.gofeed.GoEnclosure
import com.wanderwildwood.kirinuki.model.gofeed.GoFeed
import com.wanderwildwood.kirinuki.model.gofeed.GoFeedAdapter
import com.wanderwildwood.kirinuki.model.gofeed.GoPerson
import com.wanderwildwood.kirinuki.util.Either
import com.wanderwildwood.kirinuki.util.flatMap
import com.wanderwildwood.kirinuki.util.relativeLinkIntoAbsolute
import com.wanderwildwood.kirinuki.util.relativeLinkIntoAbsoluteOrThrow
import com.wanderwildwood.kirinuki.util.sloppyLinkToStrictURLOrNull
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.withContext
import kotlinx.parcelize.IgnoredOnParcel
import kotlinx.parcelize.Parcelize
import okhttp3.CacheControl
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.kodein.di.DI
import org.kodein.di.DIAware
import org.kodein.di.instance
import com.wanderwildwood.kirinuki.archmodel.FailKind
import java.io.IOException
import java.net.MalformedURLException
import java.net.URL
import java.net.URLDecoder
import java.util.Locale
import java.util.concurrent.TimeUnit

private const val YOUTUBE_CHANNEL_ID_ATTR = "data-channel-external-id"

class FeedParser(
    override val di: DI,
) : DIAware {
    private val client: OkHttpClient by instance()
    private val goFeedAdapter = GoFeedAdapter()

    /**
     * Parses all relevant information from a main site so duplicate calls aren't needed
     */
    suspend fun getSiteMetaData(url: URL): Either<FeedParserError, SiteMetaData> =
        curl(url)
            .flatMap { html ->
                getSiteMetaDataInHtml(url, html)
            }

    @VisibleForTesting
    internal fun getSiteMetaDataInHtml(
        url: URL,
        html: String,
    ): Either<FeedParserError, SiteMetaData> {
        if (!html.contains("<head>", ignoreCase = true)) {
            // Probably a a feed URL and not a page
            return Either.Left(NotHTML(url = url.toString()))
        }

        return Either.catching(
            onCatch = { t ->
                MetaDataParseError(url = url.toString(), throwable = t).also {
                    Log.w(LOG_TAG, "Error when fetching site metadata", t)
                }
            },
        ) {
            SiteMetaData(
                url = url,
                alternateFeedLinks = getAlternateFeedLinksInHtml(html, baseUrl = url),
                feedImage = getFeedIconInHtml(html, baseUrl = url),
            )
        }
    }

    @VisibleForTesting
    internal fun getFeedIconInHtml(
        html: String,
        baseUrl: URL? = null,
    ): String? {
        val doc =
            html.byteInputStream().use {
                Jsoup.parse(it, "UTF-8", baseUrl?.toString() ?: "")
            }

        return (
            doc.getElementsByAttributeValue("rel", "apple-touch-icon") +
                doc.getElementsByAttributeValue("rel", "icon") +
                doc.getElementsByAttributeValue("rel", "shortcut icon")
        ).filter { it.hasAttr("href") }
            .firstNotNullOfOrNull { e ->
                when {
                    baseUrl != null ->
                        relativeLinkIntoAbsolute(
                            base = baseUrl,
                            link = e.attr("href"),
                        )

                    else -> sloppyLinkToStrictURLOrNull(e.attr("href"))?.toString()
                }
            }
    }

    /**
     * Returns all alternate links in the HTML/XML document pointing to feeds.
     */
    private fun getAlternateFeedLinksInHtml(
        html: String,
        baseUrl: URL? = null,
    ): List<AlternateLink> {
        val doc =
            html.byteInputStream().use {
                Jsoup.parse(it, "UTF-8", "")
            }

        val feeds =
            doc
                .getElementsByAttributeValue("rel", "alternate")
                ?.filter { it.hasAttr("href") && it.hasAttr("type") }
                ?.filter {
                    val t = it.attr("type").lowercase(Locale.getDefault())
                    when {
                        t.contains("application/atom") -> true
                        t.contains("application/rss") -> true
                        // Youtube for example has alternate links with application/json+oembed type.
                        t == "application/json" -> true
                        else -> false
                    }
                }?.filter {
                    val l = it.attr("href").lowercase(Locale.getDefault())
                    try {
                        if (baseUrl != null) {
                            relativeLinkIntoAbsoluteOrThrow(base = baseUrl, link = l)
                        } else {
                            URL(l)
                        }
                        true
                    } catch (_: MalformedURLException) {
                        false
                    }
                }?.mapNotNull { e ->
                    when {
                        baseUrl != null -> {
                            try {
                                AlternateLink(
                                    type = e.attr("type"),
                                    link =
                                        relativeLinkIntoAbsoluteOrThrow(
                                            base = baseUrl,
                                            link = e.attr("href"),
                                        ),
                                )
                            } catch (e: Exception) {
                                null
                            }
                        }

                        else ->
                            sloppyLinkToStrictURLOrNull(e.attr("href"))?.let { l ->
                                AlternateLink(
                                    type = e.attr("type"),
                                    link = l,
                                )
                            }
                    }
                } ?: emptyList()

        return when {
            feeds.isNotEmpty() -> feeds
            baseUrl?.host == "www.youtube.com" || baseUrl?.host == "youtube.com" ->
                findFeedLinksForYoutube(
                    doc,
                )

            else -> emptyList()
        }
    }

    private fun findFeedLinksForYoutube(doc: Document): List<AlternateLink> {
        val channelId: String? =
            doc
                .body()
                ?.getElementsByAttribute(YOUTUBE_CHANNEL_ID_ATTR)
                ?.firstOrNull()
                ?.attr(YOUTUBE_CHANNEL_ID_ATTR)

        return when (channelId) {
            null -> emptyList()
            else ->
                listOf(
                    AlternateLink(
                        type = "atom",
                        link = URL("https://www.youtube.com/feeds/videos.xml?channel_id=$channelId"),
                    ),
                )
        }
    }

    /**
     * Fetches an address once and says what it is: a feed, a page naming a feed, or a page that
     * names none. Read off the main thread; the body is cut off at [MAX_LOOK_BYTES], which no
     * feed or page worth reading on this phone comes near.
     */
    suspend fun lookAt(url: URL): Either<FeedParserError, AddressLook> =
        withContext(IO) {
            client.curlAndOnResponse(url) { response ->
                Either.catching<FeedParserError, AddressLook>(
                    onCatch = { t -> FetchError(url = url.toString(), throwable = t) },
                ) {
                    val body = response.body
                    val bytes =
                        body.source().use { source ->
                            val buffer = okio.Buffer()
                            while (buffer.size <= MAX_LOOK_BYTES) {
                                if (source.read(buffer, 8_192) == -1L) break
                            }
                            buffer.readByteArray()
                        }
                    val contentType = body.contentType()
                    val text = String(bytes, contentType?.charset() ?: Charsets.UTF_8)
                    // Where the page was fetched from after any redirects, so relative links resolve.
                    val finalUrl = response.request.url.toUrl()
                    decideAddress(
                        contentType = contentType?.toString(),
                        body = text,
                        feedTitleIn = {
                            runCatching {
                                (parseFeedBytes(finalUrl, bytes) ?: throw IOException("Not a feed")).title
                            }
                        },
                        feedLinksIn = { getAlternateFeedLinksInHtml(it, baseUrl = finalUrl) },
                        pageTitleIn = { runCatching { Jsoup.parse(it).title() }.getOrNull() },
                        url = finalUrl.toString(),
                    )
                }
            }
        }

    /**
     * @throws IOException if request fails due to network issue for example
     */
    private suspend fun curl(url: URL) = client.curl(url)

    suspend fun parseFeedUrl(url: URL): Either<FeedParserError, ParsedFeed> =
        client
            .curlAndOnResponse(url) {
                parseFeedResponse(it)
            }.map {
                // Preserve original URL to maintain authentication data and/or tokens in query params
                // but this is also done inside parse from the request URL
                it.copy(feed_url = url.toString())
            }

    internal fun parseFeedResponse(response: Response): Either<FeedParserError, ParsedFeed> =
        response.body?.use {
            // OkHttp string method handles BOM and Content-Type header in request
            parseFeedResponse(
                response.request.url.toUrl(),
                it,
            )
        } ?: Either.Left(NoBody(url = response.request.url.toString()))

    private fun parseFeedBytes(
        url: URL,
        body: ByteArray,
    ): ParsedFeed? = parseFeedBytesOnce(url) { body }

    /**
     * The feed in the body [take] hands over, asked for once. A caller that lets go of its own
     * hold on the body lets it be freed as soon as the parser has it, before the feed is built.
     * Each item is made into an article as it is read, so the parser's whole list of items never
     * stands in memory beside the articles: a podcast of thousands of episodes needs about one
     * copy of itself, not three.
     */
    private fun parseFeedBytesOnce(
        url: URL,
        take: () -> ByteArray,
    ): ParsedFeed? = goFeedAdapter.parseBody(take) { KirinukiGoItem(it, null, url).asParsedArticle() }?.asParsedFeed(url)

    /** As [parseFeedBody], with the body handed over once by [take] (see [parseFeedBytesOnce]). */
    internal fun parseFeedBodyOnce(
        url: URL,
        take: () -> ByteArray,
    ): Either<FeedParserError, ParsedFeed> =
        Either.catching(
            onCatch = { t ->
                RSSParseError(url = url.toString(), throwable = t)
            },
        ) {
            parseFeedBytesOnce(url, take)
                ?: throw NullPointerException("Parsed feed is null")
        }

    /**
     * Takes body as bytes to handle encoding correctly
     */
    fun parseFeedResponse(
        url: URL,
        responseBody: ResponseBody,
    ): Either<FeedParserError, ParsedFeed> = readFeedBody(url, responseBody).flatMap { parseFeedBody(url, it) }

    /** The feed in [body], a response body already read whole by [readFeedBody]. */
    fun parseFeedBody(
        url: URL,
        body: ByteArray,
    ): Either<FeedParserError, ParsedFeed> =
        Either.catching(
            onCatch = { t ->
                RSSParseError(url = url.toString(), throwable = t)
            },
        ) {
            parseFeedBytes(url, body)
                ?: throw NullPointerException("Parsed feed is null")
        }

    /**
     * Takes body as bytes to handle encoding correctly
     */
    @VisibleForTesting
    internal fun parseFeedResponse(
        url: URL,
        body: String,
    ): Either<FeedParserError, ParsedFeed> =
        Either.catching(
            onCatch = { t ->
                RSSParseError(url = url.toString(), throwable = t)
            },
        ) {
            parseFeedBytes(url, body.toByteArray())
                ?: throw NullPointerException("Parsed feed is null")
        }

    companion object {
        private const val LOG_TAG = "KIRINUKI_FEEDPARSER"
        const val MAX_LOOK_BYTES = 3L * 1024 * 1024
    }
}

/** The feed in the Go parser's [json], read as [FeedParser] reads it (for tests: no native parser). */
@VisibleForTesting
internal fun GoFeedAdapter.parsedFeedOfJson(
    url: URL,
    json: ByteArray,
): ParsedFeed? = feedOfJson(json) { KirinukiGoItem(it, null, url).asParsedArticle() }?.asParsedFeed(url)

/** The feed and its articles; the feed's author stands in for an item's own, as it always has. */
private fun Pair<GoFeed, List<ParsedArticle>?>.asParsedFeed(url: URL): ParsedFeed {
    val (feed, items) = this
    val feedAuthor = feed.author?.asParsedAuthor()
    return feed.asFeed(url, items?.map { if (it.author == null && feedAuthor != null) it.copy(author = feedAuthor) else it })
}

private fun GoFeed.asFeed(
    url: URL,
    articles: List<ParsedArticle>?,
): ParsedFeed =
    ParsedFeed(
        title = title,
        home_page_url = link?.let { relativeLinkIntoAbsolute(url, it) },
        // Never take the feed's own self link as its address. The specs say to, but many feeds
        // carry a broken self link, and following it moves the subscription somewhere that
        // never updates. The address we fetched is the one that works.
        feed_url = url.toString(),
        description = description,
        user_comment = "",
        next_url = "",
        icon = image?.url?.let { relativeLinkIntoAbsolute(url, it) },
        favicon = null,
        author = author?.asParsedAuthor(),
        expired = null,
        items = articles,
    )

private fun KirinukiGoItem.asParsedArticle() =
    ParsedArticle(
        id = guid,
        url = link,
        external_url = null,
        title = title,
        content_html = content,
        content_text = plainContent,
        summary = snippet,
        image = thumbnail,
        date_published = published,
        date_modified = updated,
        author = author?.asParsedAuthor(),
        tags = categories,
        attachments = enclosures?.map { it.asParsedEnclosure() },
        hasFeedImage = thumbnail?.fromBody == false,
        chaptersUrl = podcastLinks.chaptersUrl,
        transcriptUrl = podcastLinks.transcriptUrl,
        transcriptType = podcastLinks.transcriptType,
    )

private fun GoEnclosure.asParsedEnclosure() =
    ParsedEnclosure(
        url = url,
        title = null,
        mime_type = type,
        size_in_bytes = length?.toLongOrNull(),
        duration_in_seconds = null,
    )

private fun GoPerson.asParsedAuthor() =
    ParsedAuthor(
        name = name,
        url = null,
        avatar = null,
    )

/**
 * The whole body of a feed's response, as bytes, when its type could be a feed; read up to
 * [MAX_FEED_BYTES]. A failure while reading is an [RSSParseError] carrying why, as it was when
 * reading and parsing were one step.
 */
internal fun readFeedBody(
    url: URL,
    responseBody: ResponseBody,
): Either<FeedParserError, ByteArray> {
    val primaryType = responseBody.contentType()?.type
    val subType = responseBody.contentType()?.subtype ?: ""
    return when {
        primaryType == null || primaryType == "text" || subType.contains("json") || subType.contains("xml") ->
            Either.catching(
                onCatch = { t ->
                    RSSParseError(url = url.toString(), throwable = t)
                },
            ) {
                responseBody.bytesAtMost()
            }

        else -> Either.Left(
            UnsupportedContentType(
                url = url.toString(),
                mimeType = responseBody.contentType().toString(),
            ),
        )
    }
}

/**
 * [conditions] are request headers sent as they are (a feed's If-None-Match and If-Modified-Since,
 * see FeedValidators); OkHttp leaves its own cache out of a request that carries them. [noCache]
 * leaves the cache out too, so the server is asked with nothing to answer "not modified" to.
 * Both left at their defaults, the request is the one this always made.
 */
suspend fun OkHttpClient.getResponse(
    url: URL,
    forceNetwork: Boolean = false,
    conditions: List<Pair<String, String>> = emptyList(),
    noCache: Boolean = false,
): Response {
    val request =
        Request
            .Builder()
            .url(url)
            .apply { conditions.forEach { (name, value) -> header(name, value) } }
            .run {
                if (noCache) {
                    cacheControl(CacheControl.Builder().noCache().build())
                } else if (forceNetwork) {
                    cacheControl(
                        // Set a low max age to perform a conditional request, but preventing spamming the server
                        CacheControl.Builder().maxAge(1, TimeUnit.MINUTES).build(),
                    )
                } else {
                    this
                }
            }.build()

    @Suppress("BlockingMethodInNonBlockingContext")
    val clientToUse =
        if (url.userInfo?.isNotBlank() == true) {
            val parts = url.userInfo.split(':')
            val user = parts.first()
            val pass =
                if (parts.size > 1) {
                    parts[1]
                } else {
                    ""
                }
            val decodedUser = URLDecoder.decode(user, "UTF-8")
            val decodedPass = URLDecoder.decode(pass, "UTF-8")
            val credentials = Credentials.basic(decodedUser, decodedPass)
            // The login is the feed's own: answered only to the feed's host, on its scheme and
            // port, so a redirect elsewhere (or down to http) that asks for a login gets none.
            // No proxy is given it either.
            newBuilder()
                .authenticator { _, response ->
                    withFeedLogin(feedUrl = request.url, challenged = response.request, credentials = credentials)
                }.build()
        } else {
            this
        }

    return withContext(IO) {
        clientToUse.newCall(request).execute()
    }
}

/**
 * The challenged request again with the feed's login, or null: when it already carried one, or when
 * it is not for the feed's own scheme, host and port.
 */
internal fun withFeedLogin(
    feedUrl: HttpUrl,
    challenged: Request,
    credentials: String,
): Request? {
    val target = challenged.url
    return when {
        challenged.header("Authorization") != null -> null
        target.scheme != feedUrl.scheme || target.host != feedUrl.host || target.port != feedUrl.port -> null
        else -> challenged.newBuilder().header("Authorization", credentials).build()
    }
}

/**
 * Far beyond any real feed or page (a podcast feed with its whole history runs to a few
 * megabytes): a body larger than this, or one that never ends, is refused rather than read
 * into memory until the app is closed for it.
 */
internal const val MAX_FEED_BYTES = 50L * 1024 * 1024

/** The whole body, closed after; an IOException past [maxBytes]. */
internal fun ResponseBody.bytesAtMost(maxBytes: Long = MAX_FEED_BYTES): ByteArray = bufferedAtMost(maxBytes).readByteArray()

/** The whole body as text, read as [ResponseBody.string] reads it (charset and byte order mark). */
internal fun ResponseBody.stringAtMost(maxBytes: Long = MAX_FEED_BYTES): String {
    val buffer = bufferedAtMost(maxBytes)
    return buffer.asResponseBody(contentType(), buffer.size).string()
}

/** A body longer than the most this app reads, so that a reader can be told it is too large, not broken. */
class FeedTooLargeException(
    maxBytes: Long,
) : IOException("Body larger than $maxBytes bytes")

private fun ResponseBody.bufferedAtMost(maxBytes: Long): Buffer {
    val buffer = Buffer()
    use {
        val source = source()
        while (buffer.size <= maxBytes) {
            if (source.read(buffer, 8_192) == -1L) break
        }
    }
    if (buffer.size > maxBytes) throw FeedTooLargeException(maxBytes)
    return buffer
}

suspend fun OkHttpClient.curl(url: URL): Either<FeedParserError, String> =
    curlAndOnResponse(url) {
        val contentType = it.body?.contentType()
        when (contentType?.type) {
            "text" -> {
                when (contentType.subtype) {
                    "plain", "html" -> {
                        it.body?.let { body ->
                            Either.catching(
                                onCatch = { throwable ->
                                    FetchError(
                                        throwable = throwable,
                                        url = url.toString(),
                                    )
                                },
                            ) {
                                body.stringAtMost()
                            }
                        } ?: Either.Left(
                            NoBody(
                                url = url.toString(),
                            ),
                        )
                    }

                    else ->
                        Either.Left(
                            UnsupportedContentType(
                                url = url.toString(),
                                mimeType = contentType.toString(),
                            ),
                        )
                }
            }

            else ->
                Either.Left(
                    UnsupportedContentType(
                        url = url.toString(),
                        mimeType = contentType.toString(),
                    ),
                )
        }
    }

suspend fun <T> OkHttpClient.curlAndOnResponse(
    url: URL,
    block: (suspend (Response) -> Either<FeedParserError, T>),
): Either<FeedParserError, T> =
    Either
        .catching(
            onCatch = { t ->
                FetchError(url = url.toString(), throwable = t)
            },
        ) {
            getResponse(url)
        }.flatMap { response ->
            if (response.isSuccessful) {
                response.use {
                    block(it)
                }
            } else {
                Either.Left(
                    HttpError(
                        url = url.toString(),
                        code = response.code,
                        retryAfterSeconds = response.retryAfterSeconds,
                        message = response.message,
                    ),
                )
            }
        }

@Parcelize
sealed class FeedParserError : Parcelable {
    abstract val url: String
    abstract val description: String
    abstract val throwable: Throwable?
}

@Parcelize
data object NotInitializedYet : FeedParserError() {
    @IgnoredOnParcel
    override val url: String = ""

    @IgnoredOnParcel
    override val description: String = ""

    @IgnoredOnParcel
    override val throwable: Throwable? = null
}

@Parcelize
data class FetchError(
    override val url: String,
    override val throwable: Throwable?,
    override val description: String = throwable?.message ?: "",
) : FeedParserError()

@Parcelize
data class NotHTML(
    override val url: String,
    override val description: String = "",
    override val throwable: Throwable? = null,
) : FeedParserError()

@Parcelize
data class MetaDataParseError(
    override val url: String,
    override val throwable: Throwable?,
    override val description: String = throwable?.message ?: "",
) : FeedParserError()

@Parcelize
data class RSSParseError(
    override val throwable: Throwable?,
    override val url: String,
    override val description: String = throwable?.message ?: "",
) : FeedParserError()

@Parcelize
data class JsonFeedParseError(
    override val throwable: Throwable?,
    override val url: String,
    override val description: String = throwable?.message ?: "",
) : FeedParserError()

@Parcelize
data class NoAlternateFeeds(
    override val url: String,
    override val description: String = "",
    override val throwable: Throwable? = null,
) : FeedParserError()

@Parcelize
data class HttpError(
    override val url: String,
    val code: Int,
    val message: String,
    val retryAfterSeconds: Long?,
    override val description: String = "$code: $message",
    override val throwable: Throwable? = null,
) : FeedParserError()

@Parcelize
data class UnsupportedContentType(
    override val url: String,
    val mimeType: String,
    override val description: String = mimeType,
    override val throwable: Throwable? = null,
) : FeedParserError()

@Parcelize
data class NoBody(
    override val url: String,
    override val description: String = "",
    override val throwable: Throwable? = null,
) : FeedParserError()

@Parcelize
data class NoUrl(
    override val description: String = "",
    override val url: String = "",
    override val throwable: Throwable? = null,
) : FeedParserError()

@Parcelize
data class FullTextDecodingFailure(
    override val url: String,
    override val throwable: Throwable?,
    override val description: String = throwable?.message ?: "",
) : FeedParserError()

@Parcelize
data class FullTextTooLarge(
    override val url: String,
    val maxBytes: Int,
    override val description: String = "Response body exceeded $maxBytes bytes",
    override val throwable: Throwable? = null,
) : FeedParserError()

/**
 * What a reader can be told about [error]: the server could not be reached, took too long, answered
 * with an error, broke off mid-download, sent something that is not a feed, or sent too much.
 */
fun syncFailureOf(error: FeedParserError): com.wanderwildwood.kirinuki.archmodel.SyncFailure {
    val kind =
        when (error) {
            // Before any of the body: the connection, or the server's first answer. Not a network
            // fault at all (the database, a bug): said as such, not as "could not connect".
            is FetchError ->
                error.throwable?.let { failKindOfIo(it) ?: FailKind.OTHER } ?: FailKind.NO_CONNECTION
            is HttpError -> FailKind.SERVER_ANSWERED
            // Reading the body: a network fault here is the download breaking off, not a bad feed.
            is RSSParseError -> error.throwable?.let(::failKindOfIo) ?: FailKind.NOT_A_FEED
            is JsonFeedParseError -> error.throwable?.let(::failKindOfIo) ?: FailKind.NOT_A_FEED
            is NotHTML, is MetaDataParseError, is NoAlternateFeeds, is UnsupportedContentType, is NoBody,
            -> FailKind.NOT_A_FEED
            is FullTextTooLarge -> FailKind.TOO_LARGE
            else -> FailKind.OTHER
        }
    return com.wanderwildwood.kirinuki.archmodel.SyncFailure("", kind, (error as? HttpError)?.code ?: 0)
}

/**
 * The kind of network fault [t] (or what caused it) was, or null if it was none. A connection
 * that never opened is NO_CONNECTION; one that went quiet too long, TIMED_OUT; one that opened
 * and then stopped, BROKE_OFF; a body over the limit, TOO_LARGE. A feed that ran the app out of
 * memory while it was read is TOO_LARGE as well: too large for this phone, not unreadable.
 */
internal fun failKindOfIo(t: Throwable): FailKind? {
    var cause: Throwable? = t
    var depth = 0
    while (cause != null && depth < 8) {
        when (cause) {
            is FeedTooLargeException, is OutOfMemoryError -> return FailKind.TOO_LARGE
            is java.net.SocketTimeoutException -> return FailKind.TIMED_OUT
            // OkHttp's whole-call timeout.
            is java.io.InterruptedIOException -> if (cause.message == "timeout") return FailKind.TIMED_OUT
            is java.net.UnknownHostException, is java.net.ConnectException, is java.net.NoRouteToHostException,
            is javax.net.ssl.SSLHandshakeException, is java.net.PortUnreachableException,
            -> return FailKind.NO_CONNECTION
        }
        cause = cause.cause.takeIf { it !== cause }
        depth++
    }
    return if (t is IOException || t.cause is IOException) FailKind.BROKE_OFF else null
}
