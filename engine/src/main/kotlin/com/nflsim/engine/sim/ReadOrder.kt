package com.nflsim.engine.sim

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * One read in a quarterback's progression: the man ([slot], in
 * `OffenseUnit.skillPlayers` order - receivers, tight ends, then backs) and
 * how far downfield his route takes the throw.
 */
data class Read(val slot: Int, val airYards: Int)

/**
 * The order a quarterback works a pass call (SPEC 5): read 1 is the man the
 * call names, on the concept's own route; reads 2-4 are the concept's
 * complementary routes, from `reads.json`. Men kept in to block are never a
 * read. The app's play window numbers its men from the same order.
 */
object ReadOrder {

    @Serializable
    private data class Entry(val airYards: Int, val prefer: String)

    @Serializable
    private data class Table(val starts: Map<String, Int>, val concepts: Map<String, List<Entry>>)

    private val raw: Table by lazy {
        val text = ReadOrder::class.java.getResourceAsStream("/reads.json")
            ?.bufferedReader()?.use { it.readText() }
            ?: error("no reads.json")
        Json { ignoreUnknownKeys = true }.decodeFromString(Table.serializer(), text)
    }

    private val table: Map<PassConcept, List<Entry>> by lazy {
        PassConcept.entries.associateWith { raw.concepts[it.name] ?: error("reads.json has no ${it.name}") }
    }

    private val starts: Map<PassConcept, Int> by lazy {
        PassConcept.entries.associateWith { raw.starts[it.name] ?: error("reads.json has no start for ${it.name}") }
    }

    /**
     * Where round the receivers a concept's reads 2-4 start when read 1 is a
     * tight end or back (taken modulo the receivers on the field), from
     * reads.json, so the order never hangs on the enum's.
     */
    fun receiverStart(concept: PassConcept): Int = starts.getValue(concept)

    private enum class Kind { RECEIVER, TIGHT_END, BACK }

    private fun kinds(p: Personnel): List<Kind> =
        List(p.receivers) { Kind.RECEIVER } + List(p.tightEnds) { Kind.TIGHT_END } + List(p.backs) { Kind.BACK }

    private fun kindOf(prefer: String): Kind = when (prefer) {
        "receiver" -> Kind.RECEIVER
        "tightEnd" -> Kind.TIGHT_END
        "back" -> Kind.BACK
        else -> error("reads.json: unknown kind '$prefer'")
    }

    /** The slots the call keeps in to block: backs first, then tight ends, never read 1. */
    fun blockers(call: OffensivePlayCall.Pass, personnel: Personnel = call.personnel): Set<Int> {
        val kinds = kinds(personnel)
        val first = call.primaryTarget.coerceIn(0, kinds.size - 1)
        val backs = kinds.indices.filter { kinds[it] == Kind.BACK }
        val ends = kinds.indices.filter { kinds[it] == Kind.TIGHT_END }
        return (backs + ends).filter { it != first }.take(call.extraProtectors.coerceAtLeast(0)).toSet()
    }

    /** The reads for [call], 1 to 4, read 1 first. */
    fun forCall(call: OffensivePlayCall.Pass, personnel: Personnel = call.personnel): List<Read> {
        val kinds = kinds(personnel)
        val first = call.primaryTarget.coerceIn(0, kinds.size - 1)
        val blocked = blockers(call, personnel)
        val used = mutableSetOf(first)
        val reads = mutableListOf(Read(first, call.concept.airYards))
        for (entry in table.getValue(call.concept)) {
            if (reads.size == 4) break
            // From the man past read 1, round the formation: the concept's
            // routes are spread across it, not all run by its first receiver.
            // Past a tight end or back, the receivers start where the concept
            // puts its route, so no one receiver is every concept's second read.
            val start = if (kinds[first] == Kind.RECEIVER) first + 1
                else receiverStart(call.concept) % personnel.receivers.coerceAtLeast(1)
            val open = (kinds.indices.drop(start) + kinds.indices.take(start))
                .filter { it !in used && it !in blocked }
            val slot = open.firstOrNull { kinds[it] == kindOf(entry.prefer) } ?: open.firstOrNull() ?: break
            used += slot
            reads += Read(slot, entry.airYards)
        }
        return reads
    }
}
