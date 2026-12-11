package com.wanderwildwood.kirinuki.model.gofeed

import com.squareup.moshi.JsonReader
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okio.buffer
import okio.source
import java.io.IOException

class GoFeedAdapter {
    private val moshi =
        Moshi
            .Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()

    private val goFeedAdapter = moshi.adapter<GoFeed>()
    private val goItemAdapter = moshi.adapter<GoItem>()

    @Throws(IOException::class)
    private fun fromJson(json: ByteArray): GoFeed? = goFeedAdapter.fromJson(json.decodeToString())

    @Throws(IOException::class)
    fun parseBody(body: String): GoFeed? {
        return gofeedandroid.Gofeedandroid.parseBodyString(body)?.let {
            return fromJson(it)
        }
    }

    @Throws(IOException::class)
    fun parseBody(body: ByteArray): GoFeed? {
        return gofeedandroid.Gofeedandroid.parseBodyBytes(body)?.let {
            return fromJson(it)
        }
    }

    /**
     * The feed in the body [take] hands over, without its items, and its items each made into
     * [T] by [item] as they are read: null items, and items [item] makes null, are left out. The
     * items are null when the feed has none at all. Null when the parser found no feed.
     *
     * The parser's JSON is read as it stands, never copied into a string, and each item is let go
     * once it is made into [T]: for a podcast of thousands of episodes that is the difference
     * between holding it about once and holding it three or four times over.
     */
    @Throws(IOException::class)
    fun <T : Any> parseBody(
        take: () -> ByteArray,
        item: (GoItem) -> T?,
    ): Pair<GoFeed, List<T>?>? = gofeedandroid.Gofeedandroid.parseBodyBytes(take())?.let { feedOfJson(it, item) }

    /** [parseBody]'s reading of the parser's [json], apart from the parser itself (for tests). */
    @Throws(IOException::class)
    internal fun <T : Any> feedOfJson(
        json: ByteArray,
        item: (GoItem) -> T?,
    ): Pair<GoFeed, List<T>?>? {
        var items: ArrayList<T>? = null
        val rest = LinkedHashMap<String, Any?>()
        JsonReader.of(json.inputStream().source().buffer()).use { reader ->
            if (reader.peek() == JsonReader.Token.NULL) return null
            reader.beginObject()
            while (reader.hasNext()) {
                val name = reader.nextName()
                if (name == "items" && reader.peek() == JsonReader.Token.BEGIN_ARRAY) {
                    val kept = ArrayList<T>()
                    reader.beginArray()
                    while (reader.hasNext()) {
                        if (reader.peek() == JsonReader.Token.NULL) {
                            reader.nextNull<Unit>()
                        } else {
                            goItemAdapter.fromJson(reader)?.let(item)?.let(kept::add)
                        }
                    }
                    reader.endArray()
                    items = kept
                } else {
                    rest[name] = reader.readJsonValue()
                }
            }
            reader.endObject()
        }
        val feed = goFeedAdapter.fromJsonValue(rest) ?: return null
        return feed to items
    }
}
