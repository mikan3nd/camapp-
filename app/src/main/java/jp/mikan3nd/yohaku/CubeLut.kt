package jp.mikan3nd.yohaku

import android.graphics.Bitmap
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/**
 * Parses and applies an Adobe .cube 3D LUT. A .cube file is user-imported data, so its
 * directives and values are validated before the LUT is used.
 */
class CubeLut private constructor(
    val size: Int,
    private val domainMin: FloatArray,
    private val domainMax: FloatArray,
    private val rgb: FloatArray
) {
    /** Applies this LUT to a new bitmap, preserving source alpha and leaving [source] unchanged. */
    fun applyTo(source: Bitmap): Bitmap {
        val width = source.width
        val height = source.height
        val chunkSize = minOf(width, PIXEL_CHUNK_SIZE)
        val sourceRow = IntArray(chunkSize)
        val outputRow = IntArray(chunkSize)
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)

        try {
            for (y in 0 until height) {
                var x = 0
                while (x < width) {
                    val count = minOf(chunkSize, width - x)
                    source.getPixels(sourceRow, 0, count, x, y, count, 1)
                    for (column in 0 until count) {
                        val pixel = sourceRow[column]
                        val red = (pixel ushr 16 and 0xff) / 255.0
                        val green = (pixel ushr 8 and 0xff) / 255.0
                        val blue = (pixel and 0xff) / 255.0
                        outputRow[column] = (pixel and -0x1000000) or samplePacked(red, green, blue)
                    }
                    output.setPixels(outputRow, 0, count, x, y, count, 1)
                    x += count
                }
            }
            return output
        } catch (failure: Throwable) {
            output.recycle()
            throw failure
        }
    }

    private fun samplePacked(red: Double, green: Double, blue: Double): Int {
        val maxCoordinate = (size - 1).toDouble()
        val sx = ((red - domainMin[0]) / (domainMax[0] - domainMin[0]) * maxCoordinate)
            .coerceIn(0.0, maxCoordinate)
        val sy = ((green - domainMin[1]) / (domainMax[1] - domainMin[1]) * maxCoordinate)
            .coerceIn(0.0, maxCoordinate)
        val sz = ((blue - domainMin[2]) / (domainMax[2] - domainMin[2]) * maxCoordinate)
            .coerceIn(0.0, maxCoordinate)
        val x0 = kotlin.math.floor(sx).toInt()
        val y0 = kotlin.math.floor(sy).toInt()
        val z0 = kotlin.math.floor(sz).toInt()
        val x1 = (x0 + 1).coerceAtMost(size - 1)
        val y1 = (y0 + 1).coerceAtMost(size - 1)
        val z1 = (z0 + 1).coerceAtMost(size - 1)
        val fx = sx - x0
        val fy = sy - y0
        val fz = sz - z0
        var outRed = 0.0
        var outGreen = 0.0
        var outBlue = 0.0
        for (bz in 0..1) {
            val zi = if (bz == 0) z0 else z1
            val wz = if (bz == 0) 1.0 - fz else fz
            for (gy in 0..1) {
                val yi = if (gy == 0) y0 else y1
                val wy = if (gy == 0) 1.0 - fy else fy
                for (rx in 0..1) {
                    val xi = if (rx == 0) x0 else x1
                    val wx = if (rx == 0) 1.0 - fx else fx
                    val weight = wx * wy * wz
                    val index = ((zi * size + yi) * size + xi) * 3
                    outRed += rgb[index].toDouble() * weight
                    outGreen += rgb[index + 1].toDouble() * weight
                    outBlue += rgb[index + 2].toDouble() * weight
                }
            }
        }
        return (toByte(outRed) shl 16) or (toByte(outGreen) shl 8) or toByte(outBlue)
    }

    private fun toByte(value: Double): Int =
        (value.coerceIn(0.0, 1.0) * 255.0 + 0.5).toInt()

    companion object {
        private const val MAX_SIZE = 65
        private const val MAX_TEXT_CHARS = 64 * 1024 * 1024
        private const val PIXEL_CHUNK_SIZE = 2048
        private val WHITESPACE = Regex("\\s+")

        /** Parses the UTF-8 contents of a .cube file represented as text. */
        fun parse(text: String): CubeLut {
            require(text.length <= MAX_TEXT_CHARS) { "Cube LUT text is too large" }

            var parsedSize: Int? = null
            var minDomain = floatArrayOf(0f, 0f, 0f)
            var maxDomain = floatArrayOf(1f, 1f, 1f)
            var hasMin = false
            var hasMax = false
            var sawData = false
            var values: FloatArray? = null
            var rows = 0

            for ((lineNumber, originalLine) in text.lineSequence().withIndex()) {
                var line = originalLine
                if (lineNumber == 0 && line.startsWith('\uFEFF')) line = line.substring(1)
                line = removeComment(line).trim()
                if (line.isEmpty()) continue

                val firstSpace = line.indexOfFirst { it.isWhitespace() }
                val directive = if (firstSpace < 0) line else line.substring(0, firstSpace)
                val remainder = if (firstSpace < 0) "" else line.substring(firstSpace).trim()
                when (directive) {
                    "TITLE" -> {
                        malformedUnless(!sawData && remainder.isNotEmpty(), lineNumber, "invalid TITLE")
                    }
                    "LUT_1D_SIZE" -> fail(lineNumber, "1D LUTs are not supported")
                    "LUT_3D_SIZE" -> {
                        malformedUnless(!sawData && parsedSize == null, lineNumber, "duplicate or misplaced LUT_3D_SIZE")
                        val tokens = tokens(remainder)
                        malformedUnless(tokens.size == 1, lineNumber, "LUT_3D_SIZE requires one integer")
                        val size = tokens[0].toIntOrNull()
                            ?: fail(lineNumber, "LUT_3D_SIZE must be an integer")
                        malformedUnless(size in 2..MAX_SIZE, lineNumber, "LUT_3D_SIZE must be between 2 and $MAX_SIZE")
                        parsedSize = size
                        values = FloatArray(size * size * size * 3)
                    }
                    "DOMAIN_MIN", "DOMAIN_MAX" -> {
                        malformedUnless(!sawData, lineNumber, "domain directives must precede LUT data")
                        val tokens = tokens(remainder)
                        malformedUnless(tokens.size == 3, lineNumber, "$directive requires three values")
                        val domain = FloatArray(3) { index -> parseFinite(tokens[index], lineNumber) }
                        if (directive == "DOMAIN_MIN") {
                            malformedUnless(!hasMin, lineNumber, "duplicate DOMAIN_MIN")
                            minDomain = domain
                            hasMin = true
                        } else {
                            malformedUnless(!hasMax, lineNumber, "duplicate DOMAIN_MAX")
                            maxDomain = domain
                            hasMax = true
                        }
                    }
                    else -> {
                        val lutSize = parsedSize
                            ?: fail(lineNumber, "LUT_3D_SIZE must appear before LUT data")
                        val tokens = tokens(line)
                        malformedUnless(tokens.size == 3, lineNumber, "each LUT entry must contain exactly three values")
                        val target = values ?: fail(lineNumber, "missing LUT storage")
                        malformedUnless(rows < lutSize * lutSize * lutSize, lineNumber, "too many LUT entries")
                        val base = rows * 3
                        target[base] = parseFinite(tokens[0], lineNumber)
                        target[base + 1] = parseFinite(tokens[1], lineNumber)
                        target[base + 2] = parseFinite(tokens[2], lineNumber)
                        rows++
                        sawData = true
                    }
                }
            }

            val finalSize = parsedSize ?: throw IllegalArgumentException("Missing LUT_3D_SIZE")
            val expectedRows = finalSize * finalSize * finalSize
            require(rows == expectedRows) {
                "Expected exactly $expectedRows LUT entries, found $rows"
            }
            for (axis in 0..2) {
                require(minDomain[axis] < maxDomain[axis]) {
                    "DOMAIN_MIN must be less than DOMAIN_MAX on axis $axis"
                }
            }
            return CubeLut(finalSize, minDomain, maxDomain, values!!)
        }

        /** Reads UTF-8 .cube data without closing the caller-owned [input] stream. */
        fun read(input: InputStream): CubeLut {
            val decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            val reader = BufferedReader(InputStreamReader(input, decoder))
            val text = StringBuilder()
            val buffer = CharArray(8192)
            try {
                while (true) {
                    val count = reader.read(buffer)
                    if (count < 0) break
                    require(text.length.toLong() + count <= MAX_TEXT_CHARS.toLong()) { "Cube LUT text is too large" }
                    text.append(buffer, 0, count)
                }
            } catch (failure: CharacterCodingException) {
                throw IllegalArgumentException("Cube LUT input is not valid UTF-8", failure)
            }
            return parse(text.toString())
        }

        private fun tokens(value: String): List<String> =
            if (value.isEmpty()) emptyList() else value.split(WHITESPACE).filter { it.isNotEmpty() }

        private fun parseFinite(value: String, lineNumber: Int): Float {
            val parsed = value.toFloatOrNull()
            malformedUnless(parsed != null && parsed.isFinite(), lineNumber, "invalid finite number '$value'")
            return parsed!!
        }

        private fun removeComment(line: String): String {
            var inQuote = false
            var escaped = false
            for (index in line.indices) {
                val character = line[index]
                if (escaped) {
                    escaped = false
                } else if (character == '\\' && inQuote) {
                    escaped = true
                } else if (character == '"') {
                    inQuote = !inQuote
                } else if (character == '#' && !inQuote) {
                    return line.substring(0, index)
                }
            }
            return line
        }

        private fun malformedUnless(condition: Boolean, lineNumber: Int, message: String) {
            if (!condition) fail(lineNumber, message)
        }

        private fun fail(lineNumber: Int, message: String): Nothing =
            throw IllegalArgumentException("Line ${lineNumber + 1}: $message")
    }
}
