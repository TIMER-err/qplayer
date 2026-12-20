package dev.t1m3.qplayer.app.player.lyrics

/**
 * A character range `[startChar, endChar)` in a caption line that the immersive caption
 * renderer emphasises. [groupId] pairs spans that share an accent; [strength] is `0f..1f`.
 */
data class RhymeSpan(
    val startChar: Int,
    val endChar: Int,
    val groupId: Int,
    val strength: Float = 1f,
)

/** Per-row emphasis spans for a song; [rows] lines up with the lyric timeline rows. */
data class SongRhymeMap(
    val rows: List<List<RhymeSpan>>,
) {
    fun spansFor(rowIndex: Int): List<RhymeSpan> = rows.getOrNull(rowIndex).orEmpty()

    companion object {
        val Empty = SongRhymeMap(emptyList())
    }
}