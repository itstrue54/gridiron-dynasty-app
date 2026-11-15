package com.example.nflsimtext.ui

import com.nflsim.data.roster.RosterDraft
import java.io.File

/**
 * The roster editor's one draft, kept in app storage as the roster file it
 * will become, so the maker's work survives the app closing. A missing draft
 * is an empty one. A draft that will not open is moved aside as [BAD_NAME]
 * before the editor starts a new one, so the next write cannot destroy work
 * that may still be in it: the editor always has a draft, and says when it
 * had to start again.
 */
object RosterDraftFile {
    const val NAME = "roster-draft.json"
    const val BAD_NAME = "roster-draft.bad.json"

    /** The draft, and a line for the editor to show when the one on the phone would not open. */
    data class Loaded(val draft: RosterDraft, val notice: String?)

    fun load(dir: File): Loaded {
        val file = File(dir, NAME)
        if (!file.isFile) return Loaded(RosterDraft.empty(), null)
        val draft = runCatching { file.readText() }.getOrNull()?.let { RosterDraft.open(it).draft }
        if (draft != null) return Loaded(draft, null)
        val bad = File(dir, BAD_NAME)
        val kept = runCatching {
            bad.delete()
            file.renameTo(bad) || run { file.copyTo(bad, overwrite = true); file.delete(); true }
        }.getOrDefault(false)
        return Loaded(RosterDraft.empty(),
            if (kept) "Your saved draft would not open; it was kept as $BAD_NAME and this is a new one."
            else "Your saved draft would not open, and the phone would not keep a copy; this is a new one.")
    }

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
