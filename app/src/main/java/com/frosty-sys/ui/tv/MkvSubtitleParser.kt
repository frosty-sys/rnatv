package com.frostysys.ui.tv

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets
import java.util.zip.Inflater

internal data class MkvSubtitleTrackInfo(
    val trackNumber: Int,
    val codecId: String,
    val language: String,
    val name: String,
    val isDefault: Boolean,
    val compressionAlgo: Int = -1, // 0 = zlib, 3 = header stripping
    val headerStripBytes: ByteArray = ByteArray(0)
) {
    val shortCodecLabel: String
        get() = when {
            codecId.contains("UTF8", ignoreCase = true) -> "SRT"
            codecId.contains("ASS", ignoreCase = true) -> "ASS"
            codecId.contains("SSA", ignoreCase = true) -> "SSA"
            codecId.contains("WEBVTT", ignoreCase = true) -> "VTT"
            codecId.contains("USF", ignoreCase = true) -> "USF"
            codecId.startsWith("S_TEXT/", ignoreCase = true) -> codecId.substringAfter("/").uppercase().take(8)
            else -> codecId.substringAfter("/").uppercase().take(8).ifBlank { "SUB" }
        }

    fun buildDisplayLabel(positionOneBased: Int): String {
        val parts = mutableListOf<String>()
        if (name.isNotBlank()) {
            parts.add(name)
        } else {
            parts.add("Subtitle $positionOneBased")
        }
        val cleanLang = language.takeIf { it.isNotBlank() && !it.equals("und", ignoreCase = true) }
        if (cleanLang != null && !name.contains(cleanLang, ignoreCase = true)) {
            parts.add(cleanLang.uppercase())
        }
        parts.add(shortCodecLabel)
        return parts.joinToString(" · ")
    }
}

internal data class MkvParsedHeader(
    val segmentDataOffset: Long,
    val segmentEndOffset: Long,
    val timestampScaleNs: Long,
    val tracks: List<MkvSubtitleTrackInfo>,
    val firstClusterOffset: Long
)

/**
 * Pure-Kotlin Matroska (MKV / WebM) EBML subtitle track inspector & cue extractor.
 *
 * Solves Android TV's MediaExtractor / MediaPlayer limitation where embedded Matroska text subtitles
 * (S_TEXT/UTF8, S_TEXT/ASS, S_TEXT/SSA, S_TEXT/WEBVTT, zlib-compressed or header-stripped tracks)
 * are skipped, mis-timed, or missing BlockDuration.
 *
 * Uses a fast buffered RandomAccessFile reader that seeks directly over video/audio frames so
 * multi-GB MKV movies parse in a few hundred milliseconds with minimal RAM overhead.
 */
internal object MkvSubtitleParser {

    // EBML / Matroska Element IDs
    private const val ID_EBML = 0x1A45DFA3L
    private const val ID_SEGMENT = 0x18538067L
    private const val ID_SEEK_HEAD = 0x114D9B74L
    private const val ID_SEEK = 0x4DBBL
    private const val ID_SEEK_ID = 0x53ABL
    private const val ID_SEEK_POSITION = 0x53ACL
    private const val ID_INFO = 0x1549A966L
    private const val ID_TIMESTAMP_SCALE = 0x2AD7B1L
    private const val ID_TRACKS = 0x1654AE6BL
    private const val ID_TRACK_ENTRY = 0xAEL
    private const val ID_TRACK_NUMBER = 0xD7L
    private const val ID_TRACK_TYPE = 0x83L
    private const val ID_FLAG_DEFAULT = 0x88L
    private const val ID_NAME = 0x536EL
    private const val ID_LANGUAGE = 0x22B59CL
    private const val ID_LANGUAGE_BCP47 = 0x22B59DL
    private const val ID_CODEC_ID = 0x86L
    private const val ID_CONTENT_ENCODINGS = 0x6D80L
    private const val ID_CONTENT_ENCODING = 0x6240L
    private const val ID_CONTENT_COMPRESSION = 0x5034L
    private const val ID_CONTENT_COMP_ALGO = 0x4254L
    private const val ID_CONTENT_COMP_SETTINGS = 0x4255L
    private const val ID_CLUSTER = 0x1F43B675L
    private const val ID_CLUSTER_TIMESTAMP = 0xE7L
    private const val ID_BLOCK_GROUP = 0xA0L
    private const val ID_BLOCK = 0xA1L
    private const val ID_BLOCK_DURATION = 0x9BL
    private const val ID_SIMPLE_BLOCK = 0xA3L

    private const val TRACK_TYPE_SUBTITLE = 0x11

    fun isMatroskaFile(file: File): Boolean {
        if (!file.exists() || !file.isFile || file.length() < 32L) return false
        return try {
            RandomAccessFile(file, "r").use { raf ->
                val b0 = raf.read()
                val b1 = raf.read()
                val b2 = raf.read()
                val b3 = raf.read()
                b0 == 0x1A && b1 == 0x45 && b2 == 0xDF && b3 == 0xA3
            }
        } catch (_: Exception) {
            false
        }
    }

    fun inspectHeader(file: File): MkvParsedHeader? {
        if (!isMatroskaFile(file)) return null
        return try {
            BufferedRafReader(file).use { reader ->
                val fileLen = reader.length
                val ebmlId = reader.readElementId()
                if (ebmlId != ID_EBML) return null
                val ebmlSize = reader.readVintSize()
                if (ebmlSize < 0L) return null
                reader.skip(ebmlSize)

                // Find Segment element
                var segmentDataOffset = -1L
                var segmentEndOffset = fileLen
                while (reader.position < fileLen) {
                    val id = reader.readElementId()
                    if (id < 0L) break
                    val size = reader.readVintSize()
                    if (id == ID_SEGMENT) {
                        segmentDataOffset = reader.position
                        segmentEndOffset = if (size == UNKNOWN_SIZE || size < 0L) {
                            fileLen
                        } else {
                            (segmentDataOffset + size).coerceAtMost(fileLen)
                        }
                        break
                    } else if (size >= 0L && size != UNKNOWN_SIZE) {
                        reader.skip(size)
                    } else {
                        break
                    }
                }
                if (segmentDataOffset < 0L) return null

                var timestampScaleNs = 1_000_000L
                val tracks = mutableListOf<MkvSubtitleTrackInfo>()
                var firstClusterOffset = -1L
                var tracksSeekOffset: Long? = null
                var infoSeekOffset: Long? = null
                var tracksParsed = false
                var infoParsed = false

                // Walk top-level Segment children until first Cluster (most MKVs place Info & Tracks before Cluster)
                while (reader.position < segmentEndOffset) {
                    val elemStart = reader.position
                    val id = reader.readElementId()
                    if (id < 0L) break
                    val size = reader.readVintSize()
                    val dataStart = reader.position
                    val dataEnd = if (size == UNKNOWN_SIZE || size < 0L) {
                        segmentEndOffset
                    } else {
                        (dataStart + size).coerceAtMost(segmentEndOffset)
                    }

                    when (id) {
                        ID_SEEK_HEAD -> {
                            if (size != UNKNOWN_SIZE && size > 0L) {
                                parseSeekHead(reader, dataEnd, segmentDataOffset) { seekId, absOffset ->
                                    if (seekId == ID_TRACKS && tracksSeekOffset == null) tracksSeekOffset = absOffset
                                    if (seekId == ID_INFO && infoSeekOffset == null) infoSeekOffset = absOffset
                                }
                            }
                            reader.seek(dataEnd)
                        }
                        ID_INFO -> {
                            if (size != UNKNOWN_SIZE && size > 0L) {
                                timestampScaleNs = parseInfoTimestampScale(reader, dataEnd)
                                infoParsed = true
                            }
                            reader.seek(dataEnd)
                        }
                        ID_TRACKS -> {
                            if (size != UNKNOWN_SIZE && size > 0L) {
                                tracks.addAll(parseTracks(reader, dataEnd))
                                tracksParsed = true
                            }
                            reader.seek(dataEnd)
                        }
                        ID_CLUSTER -> {
                            firstClusterOffset = elemStart
                            break
                        }
                        else -> {
                            if (size == UNKNOWN_SIZE || size < 0L) break
                            reader.seek(dataEnd)
                        }
                    }
                }

                // If Info or Tracks were placed at the end of the file, jump via SeekHead offsets
                if (!infoParsed && infoSeekOffset != null && infoSeekOffset!! in segmentDataOffset until segmentEndOffset) {
                    reader.seek(infoSeekOffset!!)
                    if (reader.readElementId() == ID_INFO) {
                        val size = reader.readVintSize()
                        if (size > 0L && size != UNKNOWN_SIZE) {
                            timestampScaleNs = parseInfoTimestampScale(reader, (reader.position + size).coerceAtMost(segmentEndOffset))
                        }
                    }
                }
                if (!tracksParsed && tracksSeekOffset != null && tracksSeekOffset!! in segmentDataOffset until segmentEndOffset) {
                    reader.seek(tracksSeekOffset!!)
                    if (reader.readElementId() == ID_TRACKS) {
                        val size = reader.readVintSize()
                        if (size > 0L && size != UNKNOWN_SIZE) {
                            tracks.addAll(parseTracks(reader, (reader.position + size).coerceAtMost(segmentEndOffset)))
                        }
                    }
                }

                MkvParsedHeader(
                    segmentDataOffset = segmentDataOffset,
                    segmentEndOffset = segmentEndOffset,
                    timestampScaleNs = timestampScaleNs.coerceAtLeast(1L),
                    tracks = tracks,
                    firstClusterOffset = if (firstClusterOffset >= 0L) firstClusterOffset else segmentDataOffset
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Extracts all timed subtitle cues for a specific Matroska subtitle track.
     */
    fun extractTrackCues(
        file: File,
        targetTrackNumber: Int,
        preParsedHeader: MkvParsedHeader? = null
    ): List<SubtitleCue> {
        val header = preParsedHeader ?: inspectHeader(file) ?: return emptyList()
        val trackInfo = header.tracks.firstOrNull { it.trackNumber == targetTrackNumber } ?: return emptyList()
        val scaleNs = header.timestampScaleNs
        val rawCues = mutableListOf<RawMkvCue>()

        try {
            BufferedRafReader(file).use { reader ->
                reader.seek(header.firstClusterOffset)
                var clusterCount = 0

                while (reader.position < header.segmentEndOffset && clusterCount < 200_000) {
                    val id = reader.readElementId()
                    if (id < 0L) break
                    val size = reader.readVintSize()
                    val dataStart = reader.position
                    val isUnknown = size == UNKNOWN_SIZE || size < 0L
                    val dataEnd = if (isUnknown) {
                        header.segmentEndOffset
                    } else {
                        (dataStart + size).coerceAtMost(header.segmentEndOffset)
                    }

                    if (id == ID_CLUSTER) {
                        clusterCount++
                        parseClusterForTrack(
                            reader = reader,
                            clusterEnd = dataEnd,
                            unknownClusterSize = isUnknown,
                            targetTrack = trackInfo,
                            timestampScaleNs = scaleNs,
                            outCues = rawCues
                        )
                        if (!isUnknown && reader.position < dataEnd) {
                            reader.seek(dataEnd)
                        }
                    } else {
                        if (isUnknown) break
                        reader.seek(dataEnd)
                    }
                }
            }
        } catch (_: Exception) {
        }

        if (rawCues.isEmpty()) return emptyList()
        rawCues.sortBy { it.startMs }

        val finalCues = ArrayList<SubtitleCue>(rawCues.size)
        for (i in rawCues.indices) {
            val cue = rawCues[i]
            val estimatedDurationMs = (1800L + (cue.text.length * 46L)).coerceIn(2200L, 6500L)
            val endMs = if (cue.durationMs != null && cue.durationMs > 0L) {
                cue.startMs + cue.durationMs
            } else {
                val nextStart = rawCues.getOrNull(i + 1)?.startMs
                if (nextStart != null && nextStart > cue.startMs) {
                    minOf(nextStart - 30L, cue.startMs + estimatedDurationMs).coerceAtLeast(cue.startMs + 800L)
                } else {
                    cue.startMs + estimatedDurationMs
                }
            }
            finalCues.add(SubtitleCue(startMs = cue.startMs, endMs = endMs, text = cue.text))
        }
        return finalCues
    }

    private data class RawMkvCue(
        val startMs: Long,
        val durationMs: Long?,
        val text: String
    )

    private fun parseSeekHead(
        reader: BufferedRafReader,
        endOffset: Long,
        segmentDataOffset: Long,
        onSeekEntry: (seekId: Long, absOffset: Long) -> Unit
    ) {
        while (reader.position < endOffset) {
            val id = reader.readElementId()
            if (id < 0L) break
            val size = reader.readVintSize()
            if (size < 0L || size == UNKNOWN_SIZE) break
            val elemEnd = (reader.position + size).coerceAtMost(endOffset)
            if (id == ID_SEEK) {
                var seekId = -1L
                var seekPos = -1L
                while (reader.position < elemEnd) {
                    val cid = reader.readElementId()
                    if (cid < 0L) break
                    val csize = reader.readVintSize()
                    if (csize < 0L || csize == UNKNOWN_SIZE) break
                    val cend = (reader.position + csize).coerceAtMost(elemEnd)
                    when (cid) {
                        ID_SEEK_ID -> seekId = reader.readUnsignedInt(csize.toInt())
                        ID_SEEK_POSITION -> seekPos = reader.readUnsignedInt(csize.toInt())
                        else -> reader.seek(cend)
                    }
                }
                if (seekId > 0L && seekPos >= 0L) {
                    onSeekEntry(seekId, segmentDataOffset + seekPos)
                }
            }
            reader.seek(elemEnd)
        }
    }

    private fun parseInfoTimestampScale(reader: BufferedRafReader, endOffset: Long): Long {
        var scale = 1_000_000L
        while (reader.position < endOffset) {
            val id = reader.readElementId()
            if (id < 0L) break
            val size = reader.readVintSize()
            if (size < 0L || size == UNKNOWN_SIZE) break
            val elemEnd = (reader.position + size).coerceAtMost(endOffset)
            if (id == ID_TIMESTAMP_SCALE && size in 1L..8L) {
                scale = reader.readUnsignedInt(size.toInt())
            }
            reader.seek(elemEnd)
        }
        return scale
    }

    private fun parseTracks(reader: BufferedRafReader, endOffset: Long): List<MkvSubtitleTrackInfo> {
        val result = mutableListOf<MkvSubtitleTrackInfo>()
        while (reader.position < endOffset) {
            val id = reader.readElementId()
            if (id < 0L) break
            val size = reader.readVintSize()
            if (size < 0L || size == UNKNOWN_SIZE) break
            val elemEnd = (reader.position + size).coerceAtMost(endOffset)
            if (id == ID_TRACK_ENTRY) {
                parseTrackEntry(reader, elemEnd)?.let { result.add(it) }
            }
            reader.seek(elemEnd)
        }
        return result
    }

    private fun parseTrackEntry(reader: BufferedRafReader, endOffset: Long): MkvSubtitleTrackInfo? {
        var trackNumber = -1
        var trackType = -1
        var codecId = ""
        var language = ""
        var languageBcp47 = ""
        var name = ""
        var isDefault = true // Matroska spec default for FlagDefault is 1
        var compAlgo = -1
        var headerStripBytes = ByteArray(0)

        while (reader.position < endOffset) {
            val id = reader.readElementId()
            if (id < 0L) break
            val size = reader.readVintSize()
            if (size < 0L || size == UNKNOWN_SIZE) break
            val elemEnd = (reader.position + size).coerceAtMost(endOffset)
            when (id) {
                ID_TRACK_NUMBER -> trackNumber = reader.readUnsignedInt(size.toInt()).toInt()
                ID_TRACK_TYPE -> trackType = reader.readUnsignedInt(size.toInt()).toInt()
                ID_FLAG_DEFAULT -> isDefault = reader.readUnsignedInt(size.toInt()) != 0L
                ID_CODEC_ID -> codecId = reader.readString(size.toInt())
                ID_LANGUAGE -> language = reader.readString(size.toInt())
                ID_LANGUAGE_BCP47 -> languageBcp47 = reader.readString(size.toInt())
                ID_NAME -> name = reader.readString(size.toInt())
                ID_CONTENT_ENCODINGS -> {
                    val (algo, strip) = parseContentEncodings(reader, elemEnd)
                    compAlgo = algo
                    headerStripBytes = strip
                }
            }
            reader.seek(elemEnd)
        }

        if (trackType != TRACK_TYPE_SUBTITLE || trackNumber <= 0) return null
        // Only support text-based subtitle codecs (skip bitmap PGS / VobSub which require image decoders)
        val isTextCodec = codecId.startsWith("S_TEXT/", ignoreCase = true) ||
            codecId.equals("S_UTF8", ignoreCase = true) ||
            codecId.contains("ASS", ignoreCase = true) ||
            codecId.contains("SSA", ignoreCase = true) ||
            codecId.contains("WEBVTT", ignoreCase = true) ||
            codecId.contains("SRT", ignoreCase = true)
        if (!isTextCodec) return null

        return MkvSubtitleTrackInfo(
            trackNumber = trackNumber,
            codecId = codecId,
            language = languageBcp47.ifBlank { language }.ifBlank { "und" },
            name = name.trim(),
            isDefault = isDefault,
            compressionAlgo = compAlgo,
            headerStripBytes = headerStripBytes
        )
    }

    private fun parseContentEncodings(reader: BufferedRafReader, endOffset: Long): Pair<Int, ByteArray> {
        var algo = -1
        var settings = ByteArray(0)
        while (reader.position < endOffset) {
            val id = reader.readElementId()
            if (id < 0L) break
            val size = reader.readVintSize()
            if (size < 0L || size == UNKNOWN_SIZE) break
            val elemEnd = (reader.position + size).coerceAtMost(endOffset)
            if (id == ID_CONTENT_ENCODING) {
                while (reader.position < elemEnd) {
                    val cid = reader.readElementId()
                    if (cid < 0L) break
                    val csize = reader.readVintSize()
                    if (csize < 0L || csize == UNKNOWN_SIZE) break
                    val cend = (reader.position + csize).coerceAtMost(elemEnd)
                    if (cid == ID_CONTENT_COMPRESSION) {
                        algo = 0 // Matroska default ContentCompAlgo when element present is 0 (zlib)
                        while (reader.position < cend) {
                            val pid = reader.readElementId()
                            if (pid < 0L) break
                            val psize = reader.readVintSize()
                            if (psize < 0L || psize == UNKNOWN_SIZE) break
                            val pend = (reader.position + psize).coerceAtMost(cend)
                            when (pid) {
                                ID_CONTENT_COMP_ALGO -> algo = reader.readUnsignedInt(psize.toInt()).toInt()
                                ID_CONTENT_COMP_SETTINGS -> settings = reader.readBytes(psize.toInt())
                            }
                            reader.seek(pend)
                        }
                    }
                    reader.seek(cend)
                }
            }
            reader.seek(elemEnd)
        }
        return algo to settings
    }

    private fun parseClusterForTrack(
        reader: BufferedRafReader,
        clusterEnd: Long,
        unknownClusterSize: Boolean,
        targetTrack: MkvSubtitleTrackInfo,
        timestampScaleNs: Long,
        outCues: MutableList<RawMkvCue>
    ) {
        var clusterTimestamp = 0L
        while (reader.position < clusterEnd) {
            val elemStart = reader.position
            val id = reader.readElementId()
            if (id < 0L) break

            // For unknown-size clusters, stop immediately if we hit the next top-level element
            if (unknownClusterSize && (id == ID_CLUSTER || id == ID_TRACKS || id == ID_INFO || id == ID_SEEK_HEAD || id == 0x1C53BB6BL || id == 0x1254C367L)) {
                reader.seek(elemStart)
                return
            }

            val size = reader.readVintSize()
            if (size < 0L || size == UNKNOWN_SIZE) break
            val elemEnd = (reader.position + size).coerceAtMost(clusterEnd)

            when (id) {
                ID_CLUSTER_TIMESTAMP -> {
                    clusterTimestamp = reader.readUnsignedInt(size.toInt())
                }
                ID_SIMPLE_BLOCK -> {
                    readBlockPayloadIfMatching(
                        reader = reader,
                        blockEnd = elemEnd,
                        targetTrack = targetTrack
                    )?.let { (relTs, rawBytes) ->
                        val text = decodeMkvSubtitleBytes(rawBytes, targetTrack)
                        if (text.isNotBlank()) {
                            val startMs = ((clusterTimestamp + relTs) * timestampScaleNs / 1_000_000L).coerceAtLeast(0L)
                            outCues.add(RawMkvCue(startMs = startMs, durationMs = null, text = text))
                        }
                    }
                }
                ID_BLOCK_GROUP -> {
                    var blockRelTs: Long? = null
                    var blockBytes: ByteArray? = null
                    var blockDurationScaled: Long? = null

                    while (reader.position < elemEnd) {
                        val cid = reader.readElementId()
                        if (cid < 0L) break
                        val csize = reader.readVintSize()
                        if (csize < 0L || csize == UNKNOWN_SIZE) break
                        val cend = (reader.position + csize).coerceAtMost(elemEnd)

                        when (cid) {
                            ID_BLOCK -> {
                                val matched = readBlockPayloadIfMatching(
                                    reader = reader,
                                    blockEnd = cend,
                                    targetTrack = targetTrack
                                )
                                if (matched != null) {
                                    blockRelTs = matched.first
                                    blockBytes = matched.second
                                } else {
                                    // Not our track — skip remaining BlockGroup children immediately
                                    reader.seek(elemEnd)
                                    break
                                }
                            }
                            ID_BLOCK_DURATION -> {
                                blockDurationScaled = reader.readUnsignedInt(csize.toInt())
                            }
                        }
                        reader.seek(cend)
                    }

                    if (blockRelTs != null && blockBytes != null) {
                        val text = decodeMkvSubtitleBytes(blockBytes, targetTrack)
                        if (text.isNotBlank()) {
                            val startMs = ((clusterTimestamp + blockRelTs) * timestampScaleNs / 1_000_000L).coerceAtLeast(0L)
                            val durMs = blockDurationScaled?.let { (it * timestampScaleNs / 1_000_000L).coerceAtLeast(100L) }
                            outCues.add(RawMkvCue(startMs = startMs, durationMs = durMs, text = text))
                        }
                    }
                }
            }
            reader.seek(elemEnd)
        }
    }

    private fun readBlockPayloadIfMatching(
        reader: BufferedRafReader,
        blockEnd: Long,
        targetTrack: MkvSubtitleTrackInfo
    ): Pair<Long, ByteArray>? {
        val trackNum = reader.readVintSize().toInt()
        if (trackNum != targetTrack.trackNumber) return null
        if (reader.position + 3L > blockEnd) return null
        val hi = reader.readByte()
        val lo = reader.readByte()
        val flags = reader.readByte()
        if (hi < 0 || lo < 0 || flags < 0) return null
        val relTs = (((hi shl 8) or lo).toShort()).toLong()
        val payloadLen = (blockEnd - reader.position).toInt()
        if (payloadLen <= 0 || payloadLen > 512 * 1024) return null
        val bytes = reader.readBytes(payloadLen)
        return relTs to bytes
    }

    private fun decodeMkvSubtitleBytes(
        rawBytes: ByteArray,
        track: MkvSubtitleTrackInfo
    ): String {
        val unpacked = when (track.compressionAlgo) {
            0 -> inflateZlib(rawBytes)
            3 -> if (track.headerStripBytes.isNotEmpty()) {
                ByteArray(track.headerStripBytes.size + rawBytes.size).apply {
                    System.arraycopy(track.headerStripBytes, 0, this, 0, track.headerStripBytes.size)
                    System.arraycopy(rawBytes, 0, this, track.headerStripBytes.size, rawBytes.size)
                }
            } else rawBytes
            else -> rawBytes
        }
        return cleanMkvSubtitlePayload(unpacked, track.codecId)
    }

    private fun inflateZlib(input: ByteArray): ByteArray {
        val inflater = Inflater()
        return try {
            inflater.setInput(input)
            val out = ByteArrayOutputStream(input.size * 2)
            val buf = ByteArray(2048)
            var guard = 0
            while (!inflater.finished() && guard < 128) {
                val count = inflater.inflate(buf)
                if (count > 0) {
                    out.write(buf, 0, count)
                } else if (inflater.needsInput() || inflater.needsDictionary()) {
                    break
                }
                guard++
            }
            if (out.size() > 0) out.toByteArray() else input
        } catch (_: Exception) {
            input
        } finally {
            inflater.end()
        }
    }

    internal fun cleanMkvSubtitlePayload(bytes: ByteArray, codecOrMime: String): String {
        var text = String(bytes, StandardCharsets.UTF_8)
            .removePrefix("\uFEFF")
            .replace("\u0000", "")
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .trim()
        if (text.isEmpty()) return ""

        val isAss = codecOrMime.contains("ass", ignoreCase = true) ||
            codecOrMime.contains("ssa", ignoreCase = true) ||
            text.startsWith("Dialogue:", ignoreCase = true)

        if (isAss) {
            // Skip ASS vector drawing instructions (e.g., {\p1}m 0 0 l 100 100...)
            if (Regex("\\{[^}]*\\\\p[1-9][^}]*\\}").containsMatchIn(text)) {
                return ""
            }
            // Matroska S_TEXT/ASS packets: ReadOrder,Layer,Style,Name,MarginL,MarginR,MarginV,Effect,Text (8 commas)
            // Standard ASS Dialogue line: Dialogue: Layer,Start,End,Style,Name,MarginL,MarginR,MarginV,Effect,Text (9 commas)
            val targetCommas = if (text.startsWith("Dialogue:", ignoreCase = true)) 9 else 8
            var commas = 0
            var cutIdx = -1
            for (i in text.indices) {
                if (text[i] == ',') {
                    commas++
                    if (commas == targetCommas) {
                        cutIdx = i + 1
                        break
                    }
                }
            }
            if (cutIdx in 1..text.length) {
                text = text.substring(cutIdx)
            }
        }

        return text
            .replace(Regex("\\{[^}]*\\}"), "")
            .replace(Regex("<[^>]*>"), "")
            .replace("\\N", "\n")
            .replace("\\n", "\n")
            .replace("\\h", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
            .trim()
    }

    private const val UNKNOWN_SIZE = -2L

    /**
     * Fast buffered seekable wrapper around RandomAccessFile for scanning multi-GB MKV containers.
     */
    private class BufferedRafReader(file: File, bufferSize: Int = 64 * 1024) : AutoCloseable {
        private val raf = RandomAccessFile(file, "r")
        val length: Long = raf.length()
        private val buf = ByteArray(bufferSize)
        private var bufFileStart: Long = 0L
        private var bufValidLen: Int = 0
        private var bufPos: Int = 0

        val position: Long
            get() = bufFileStart + bufPos

        fun seek(newPos: Long) {
            val clamped = newPos.coerceIn(0L, length)
            if (clamped >= bufFileStart && clamped <= bufFileStart + bufValidLen) {
                bufPos = (clamped - bufFileStart).toInt()
            } else {
                raf.seek(clamped)
                bufFileStart = clamped
                bufValidLen = 0
                bufPos = 0
            }
        }

        fun skip(bytes: Long) {
            if (bytes > 0L) seek(position + bytes)
        }

        private fun ensureAvailable(): Boolean {
            if (bufPos < bufValidLen) return true
            val nextFilePos = bufFileStart + bufValidLen
            if (nextFilePos >= length) return false
            raf.seek(nextFilePos)
            val read = raf.read(buf)
            if (read <= 0) return false
            bufFileStart = nextFilePos
            bufValidLen = read
            bufPos = 0
            return true
        }

        fun readByte(): Int {
            if (!ensureAvailable()) return -1
            return buf[bufPos++].toInt() and 0xFF
        }

        fun readBytes(count: Int): ByteArray {
            if (count <= 0) return ByteArray(0)
            val out = ByteArray(count)
            var offset = 0
            while (offset < count) {
                if (!ensureAvailable()) break
                val avail = bufValidLen - bufPos
                val toCopy = minOf(avail, count - offset)
                System.arraycopy(buf, bufPos, out, offset, toCopy)
                bufPos += toCopy
                offset += toCopy
            }
            return if (offset == count) out else out.copyOf(offset)
        }

        fun readUnsignedInt(byteCount: Int): Long {
            var value = 0L
            for (i in 0 until byteCount.coerceIn(0, 8)) {
                val b = readByte()
                if (b < 0) break
                value = (value shl 8) or b.toLong()
            }
            return value
        }

        fun readString(byteCount: Int): String {
            if (byteCount <= 0 || byteCount > 4096) return ""
            val bytes = readBytes(byteCount)
            var end = bytes.size
            while (end > 0 && bytes[end - 1].toInt() == 0) end--
            return String(bytes, 0, end, StandardCharsets.UTF_8)
        }

        fun readElementId(): Long {
            val first = readByte()
            if (first <= 0) return -1L
            var mask = 0x80
            var lengthBytes = 1
            while (lengthBytes <= 4 && (first and mask) == 0) {
                mask = mask shr 1
                lengthBytes++
            }
            if (lengthBytes > 4) return -1L
            var value = first.toLong()
            for (i in 1 until lengthBytes) {
                val b = readByte()
                if (b < 0) return -1L
                value = (value shl 8) or b.toLong()
            }
            return value
        }

        fun readVintSize(): Long {
            val first = readByte()
            if (first <= 0) return -1L
            var mask = 0x80
            var lengthBytes = 1
            while (lengthBytes <= 8 && (first and mask) == 0) {
                mask = mask shr 1
                lengthBytes++
            }
            if (lengthBytes > 8) return -1L
            val firstBits = (first and (mask - 1)).toLong()
            var value = firstBits
            var allOnes = firstBits == (mask - 1).toLong()
            for (i in 1 until lengthBytes) {
                val b = readByte()
                if (b < 0) return -1L
                if (b != 0xFF) allOnes = false
                value = (value shl 8) or b.toLong()
            }
            return if (allOnes) UNKNOWN_SIZE else value
        }

        override fun close() {
            runCatching { raf.close() }
        }
    }
}
