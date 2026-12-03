package com.wanderwildwood.kirinuki.podcast

import android.content.Context
import android.os.Environment
import java.io.File

/** Where the sound of an episode is kept: the phone's own storage, or a card in the slot. */
enum class EpisodePlace { PHONE, CARD }

fun episodePlaceFromString(value: String?): EpisodePlace =
    EpisodePlace.entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: EpisodePlace.PHONE

internal const val EPISODES_DIR = "episodes"

/**
 * What an episode of unknown size is assumed to need. Feeds do not keep the length a feed
 * declares, and most episodes are well under this; it is only there so a nearly full card is
 * said so before a download starts, not after it breaks off.
 */
const val UNKNOWN_EPISODE_BYTES = 100L * 1024 * 1024

/** The room an episode needs: its declared length, or [UNKNOWN_EPISODE_BYTES] when there is none. */
fun spaceNeeded(enclosureLength: Long?): Long =
    if (enclosureLength != null && enclosureLength > 0L) enclosureLength else UNKNOWN_EPISODE_BYTES

fun hasRoomFor(
    freeBytes: Long,
    enclosureLength: Long?,
): Boolean = freeBytes >= spaceNeeded(enclosureLength)

/**
 * The app's folder on a removable volume, from what Android lists for every volume (the
 * phone's own first, null for one that is not there). [usable] says whether a volume is
 * removable and mounted.
 */
fun cardFolder(
    volumes: List<File?>,
    usable: (File) -> Boolean,
): File? = volumes.drop(1).filterNotNull().firstOrNull(usable)

/**
 * The two places an episode can be kept. Nothing here needs a permission: both are the app's
 * own folders, and the card's goes when the app is uninstalled.
 */
class EpisodeVolumes(
    context: Context,
) {
    private val appContext = context.applicationContext

    fun phone(): File? = appContext.getExternalFilesDir(EPISODES_DIR)

    /** The folder on a mounted removable card, or null when there is none in the slot. */
    fun card(): File? =
        cardFolder(appContext.getExternalFilesDirs(null).toList()) {
            Environment.isExternalStorageRemovable(it) && Environment.getExternalStorageState(it) == Environment.MEDIA_MOUNTED
        }?.resolve(EPISODES_DIR)

    /** Every place an episode may be found now: the card only while it is mounted. */
    fun all(): List<File> = listOfNotNull(phone(), card())

    fun of(place: EpisodePlace): File? = if (place == EpisodePlace.CARD) card() ?: phone() else phone()
}
