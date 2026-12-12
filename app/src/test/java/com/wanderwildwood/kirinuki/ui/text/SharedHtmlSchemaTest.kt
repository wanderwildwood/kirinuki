package com.wanderwildwood.kirinuki.ui.text

import org.ccil.cowan.tagsoup.HTMLSchema
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame

/** The converters of one thread share a TagSoup schema, and read every document as with a new one. */
class SharedHtmlSchemaTest {
    // Unknown tags (which the parser adds to a schema), entities, lists, skipped script, image alt text.
    private val documents =
        listOf(
            "<p>Plain <b>bold</b> and <i>slanted</i>.</p>",
            "<custom-tag>inside an unknown tag</custom-tag> after it",
            "<o:p>Word's own tag</o:p><p>next &amp; last &eacute;t&eacute; &nbsp;here</p>",
            "<ul><li>one</li><li>two<ol><li>a</li><li>b</li></ol></li></ul>",
            "<script>var x = 1;</script><style>p {}</style>Text <custom-tag>again</custom-tag>",
            "<img alt=\"A drawing\" src=\"x.png\">",
            "<div><blah><p>An unknown tag around a paragraph</p></blah><h2>Heading</h2></div>",
            "<table><tr><td>cell</td><custom-tag>in a table</custom-tag></tr></table>",
            "Just text, no tags at all",
            "<p>Unclosed <b>bold <i>and slanted",
            "",
        )

    private fun fresh(html: String) = HtmlToPlainTextConverter(HTMLSchema()).convert(html)

    @Test
    fun sharedSchemaReadsAsANewOne() {
        val expected = documents.map(::fresh)
        // Twice over, and backwards: an unknown tag is then already in the schema the second time.
        val orders = listOf(documents + documents, (documents + documents).reversed())
        for (order in orders) {
            val got = order.map { HtmlToPlainTextConverter().convert(it) }
            assertEquals(order.map { expected[documents.indexOf(it)] }, got)
        }
    }

    @Test
    fun oneSchemaPerThread() {
        val here = sharedHtmlSchema()
        assertSame(here, sharedHtmlSchema())
        var there: HTMLSchema? = null
        Thread { there = sharedHtmlSchema() }.apply { start() }.join()
        assertNotSame(here, there)
    }

    @Test
    fun schemaMadeAgainAfterManyUses() {
        val firstAndLast = arrayOfNulls<HTMLSchema>(3)
        Thread {
            firstAndLast[0] = sharedHtmlSchema()
            repeat(1998) { sharedHtmlSchema() }
            firstAndLast[1] = sharedHtmlSchema()
            firstAndLast[2] = sharedHtmlSchema()
        }.apply { start() }.join()
        // 2000 uses of the first: the 2001st is a new one.
        assertSame(firstAndLast[0], firstAndLast[1])
        assertNotSame(firstAndLast[0], firstAndLast[2])
    }

    @Test
    fun convertersOnManyThreadsAgree() {
        val expected = documents.map(::fresh)
        val results = arrayOfNulls<List<String>>(4)
        (0 until 4)
            .map { i ->
                Thread { results[i] = (1..50).flatMap { documents.map { HtmlToPlainTextConverter().convert(it) } } }
            }.onEach { it.start() }
            .forEach { it.join() }
        for (r in results) assertEquals((1..50).flatMap { expected }, r)
    }
}
