package com.example.nflsimtext.ui

import com.nflsim.data.roster.RosterDraft
import java.io.File

/**
 * The roster editor's one draft, kept in app storage as the roster file it
 * will become, so the maker's work survives the app closing. A draft that is
 * missing or will not open is an empty one: the editor always has a draft.
 */
object RosterDraftFile {
    const val NAME = "roster-draft.json"

    fun load(dir: File): RosterDraft =
        runCatching { File(dir, NAME).takeIf { it.isFile }?.readText() }.getOrNull()
            ?.let { RosterDraft.open(it).draft }
            ?: RosterDraft.empty()

    /** Written beside the draft and moved over it, so the app dying mid-write leaves the last draft whole. */
    fun save(dir: File, draft: RosterDraft) {
        dir.mkdirs()
        val next = File(dir, "$NAME.tmp")
        next.writeText(draft.toJson())
        if (!next.renameTo(File(dir, NAME))) {
            File(dir, NAME).delete()
            next.renameTo(File(dir, NAME))
        }
    }

    fun clear(dir: File) {
        File(dir, NAME).delete()
        File(dir, "$NAME.tmp").delete()
    }
}
