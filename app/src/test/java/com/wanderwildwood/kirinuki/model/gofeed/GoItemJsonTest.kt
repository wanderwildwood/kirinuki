package com.wanderwildwood.kirinuki.model.gofeed

import com.squareup.moshi.Moshi
import com.squareup.moshi.adapter
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import org.junit.Test
import kotlin.test.assertEquals

class GoItemJsonTest {
    private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()

    // The Go side writes the iTunes fields under "itunesExt"; they must reach GoItem.iTunesExt.
    @OptIn(ExperimentalStdlibApi::class)
    @Test
    fun itunesExtKeyFillsITunesExt() {
        val json = """{"title":"Ridge walk","itunesExt":{"summary":"The whole show notes."}}"""
        val item = moshi.adapter<GoItem>().fromJson(json)
        assertEquals("The whole show notes.", item?.iTunesExt?.summary)
    }
}
