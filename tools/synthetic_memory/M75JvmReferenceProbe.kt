package app.apexview.tiled

import java.io.File

/** Reference composer on exactly the clear synthetic input and cell mapping used by Rust.
 * Host-only; never linked into the Android runtime. */
fun main(args: Array<String>) {
    require(args.size == 8) { "inputs output case feeds columns rows mixed fps" }
    val input = File(args[0])
    val out = File(args[1])
    val name = args[2]
    val count = args[3].toInt()
    val cols = args[4].toInt()
    val rows = args[5].toInt()
    val mixed = args[6].toBooleanStrict()
    val fps = args[7].toInt()
    require(count in 3..8 && cols in 1..4 && rows in 1..4 && fps in listOf(25, 50))
    require(!mixed || (cols >= 2 && rows >= 2))
    val cells = ArrayList<HevcTizenGridComposer.CellSelection>()
    var next = if (mixed) 1 else 0
    for (y in 0 until rows) for (x in 0 until cols) {
        val primary = mixed && x < 2 && y < 2
        cells += HevcTizenGridComposer.CellSelection(
            if (primary) 0 else (next++).coerceAtMost(count - 1),
            if (primary) y * 2 + x else 0, x, y)
    }
    require(next >= count)
    val native = File(input.parentFile.parentFile, "native")
    val inits = List(count) { File(input, "feed-$it-init.mp4").readBytes() }
    var previousInit: ByteArray? = null
    val nativeInit = File(native, "$name-init.mp4").readBytes()
    val nativeReport = CmafBoxInspector.inspect(nativeInit)
    val nativeSps = nativeReport.tracks.single().hevcConfiguration!!.sps.single()
    for (gop in 0..1) {
        val feeds = inits.mapIndexed { i, init ->
            HevcClearCmafGridComposer.Feed(init,
                listOf(File(input, "feed-$i-fragment-$gop.m4s").readBytes()), "synthetic-$i")
        }
        val result = HevcClearCmafGridComposer.compose(HevcClearCmafGridComposer.Request(
            feeds, HevcOutputGridDimensions(cols, rows), cells,
            outputTrackId = 9, firstOutputSequenceNumber = gop + 1L, frameRateNumerator = fps))
        check(result.sampleCount == 12 && result.fragmentCount == 1)
        check(result.codedWidth == nativeSps.width && result.codedHeight == nativeSps.height)
        check(result.displayWidth == nativeSps.displayWidth && result.displayHeight == nativeSps.displayHeight)
        val init = result.initializationSegment
        previousInit?.let { check(it.contentEquals(init)) { "reference init differs across independent GOPs" } }
        previousInit = init
        val media = result.mediaFragments.single()
        val referenceReport = CmafBoxInspector.inspect(init)
        val actual = CmafBoxInspector.inspect(media, referenceReport).fragments.single()
        val expected = CmafBoxInspector.inspect(
            File(native, "$name-fragment-$gop.m4s").readBytes(), nativeReport).fragments.single()
        check(actual.baseDecodeTimeTicks == expected.baseDecodeTimeTicks)
        check(actual.sampleCount == expected.sampleCount)
        check(actual.sampleTimings.map { it.copy(sampleSizeBytes = null) } ==
            expected.sampleTimings.map { it.copy(sampleSizeBytes = null) }) {
            "reference/native sample timing or flags mismatch case=$name gop=$gop"
        }
        File(out, "$name-init.mp4").writeBytes(init)
        File(out, "$name-fragment-$gop.m4s").writeBytes(media)
        println("M75_JVM_REFERENCE case=$name gop=$gop samples=${actual.sampleCount} bytes=${media.size}")
    }
    File(out, "$name.mp4").outputStream().use { stream ->
        stream.write(requireNotNull(previousInit))
        for (gop in 0..1) File(out, "$name-fragment-$gop.m4s").inputStream().use { it.copyTo(stream) }
    }
}
