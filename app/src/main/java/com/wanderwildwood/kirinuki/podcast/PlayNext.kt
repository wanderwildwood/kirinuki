package com.wanderwildwood.kirinuki.podcast

/**
 * The episode to start when [currentId] ends: the next one down the show's list, in the order
 * the list shows them, leaving out any already played. Null when nothing is left, and the
 * player stops as it always did.
 *
 * [shownIds] is the show's episodes in the order they are listed.
 */
fun nextToPlayId(
    shownIds: List<Long>,
    currentId: Long,
    isPlayed: (Long) -> Boolean,
): Long? {
    val at = shownIds.indexOf(currentId)
    if (at < 0) return null
    return shownIds.drop(at + 1).firstOrNull { !isPlayed(it) }
}
