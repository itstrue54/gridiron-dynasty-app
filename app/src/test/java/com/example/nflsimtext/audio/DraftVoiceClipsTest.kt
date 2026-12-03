package com.example.nflsimtext.audio

import com.nflsim.engine.gen.LeagueGenerator
import com.nflsim.engine.narrative.DraftCommentary
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * The commentator's recordings (SPEC 8.5) match what draft night asks for:
 * a clip for every slot, round, club, position and analyst line, and each
 * one recorded from the words the game says now. A line changed in
 * narrative/draft.json fails here until it is recorded again with
 * tools/draft-voice.
 */
class DraftVoiceClipsTest {

    private val clips = DraftCommentary.voiceClips(LeagueGenerator.teamSeeds.map { Triple(it.abbrev, it.city, it.nickname) })

    @Test
    fun `every clip draft night can name ships with the app, and nothing else does`() {
        val shipped = File("src/main/assets/${DraftVoice.DIR}").list().orEmpty()
            .filter { it.endsWith(DraftVoice.EXT) }.map { it.removeSuffix(DraftVoice.EXT) }.toSet()
        assertEquals(clips.keys - shipped, emptySet<String>())
        assertEquals(shipped - clips.keys, emptySet<String>())
    }

    @Test
    fun `every clip was recorded from the line the game says now`() {
        val line = Regex("""^\s*"([a-z0-9_]+)":\s*"(.*)",?$""")
        val recorded = File("../tools/draft-voice/clips.json").readLines()
            .mapNotNull { line.find(it)?.destructured?.let { (k, v) -> k to v.replace("\\\"", "\"") } }.toMap()
        assertEquals(clips, recorded)
    }
}
