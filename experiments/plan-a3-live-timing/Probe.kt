package app.grandvisor

/** Compiled against the actual app runtime classes and extracted production
 * JNI symbols. Synthetic records; no live connection or device claim. */
fun main() {
    val start = 1_800_000_000_000L
    fun row(i: Int) = streamLine(i * 100L, """{"Lines":{"16":{"Position":${i % 20 + 1}}}}""")
    val owner = DriverTimingParser.RetainedLiveHistory(start, true)
    val initial = (0 until 2048).joinToString("") { row(it) }
    val first = checkNotNull(owner.append(initial, "")).getValue("16")
    check(first.snapshotTimeline.handle > 0)
    val tail = (2048 until 2080).joinToString("") { row(it) }
    val second = checkNotNull(owner.append(tail, "")).getValue("16")
    val reference = DriverTimingParser.parse(initial + tail, start).getValue("16")
    check(second.snapshotTimeline.handle > 0)
    check(second.times.contentEquals(reference.times))
    check(second.states.size == reference.states.size)
    for (i in reference.states.indices) check(second.atSnapshot(i, second.snapshotTimeline[i]) == reference.atSnapshot(i, reference.snapshotTimeline[i])) { "snapshot mismatch at $i" }
    check(first.snapshotTimeline.size == 2048)
    check(owner.nativeRecords == 2080 && owner.consumedRecords == 2080L)
    check(checkNotNull(owner.append("", "")).getValue("16") === second)
    check(owner.append(row(0), "") == null)
    check(owner.consumedRecords == 2080L)
    fun state(i: Int, fields: String) = streamLine((3000 + i) * 100L, """{"Lines":{"16":{$fields},"44":{"Position":2}}}""")
    val records = listOf(
        state(0, """"InPit":true,"NumberOfLaps":0"""),
        state(1, """"InPit":false,"PitOut":true"""),
        state(2, """"NumberOfLaps":2"""),
        state(3, """"NumberOfLaps":1"""),
        state(4, """"NumberOfLaps":2"""),
    )
    val stateOwner = DriverTimingParser.RetainedLiveHistory(start, true)
    for (record in records) checkNotNull(stateOwner.append(record, ""))
    val stateRef = LiveTimingArchive.RetainedLiveStates(start, false).apply {
        records.forEach(::append)
    }.publish()
    val actual = stateOwner.states()
    check(stateOwner.nativeRecords == records.size)
    check(actual.crossings == stateRef.crossings)
    for ((key, expected) in stateRef.states) {
        val got = actual.states.getValue(key)
        check(got.t.contentEquals(expected.t) && got.s.contentEquals(expected.s))
    }
    println("A3_RETAINED_LIVE_TIMING_HOST_JNI_PASS records=2080 native_records=2080 append_only=EXACT shared_sealed_history=EXACT old_publication=IMMUTABLE late_record=REJECTED live_state_corrections=EXACT")
}
