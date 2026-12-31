package io.github.redshark_dev.remora

import kotlin.math.abs

/** Modules on each side of version 5. With level L it holds 106 bytes, more than any link to YouTube has. */
const val QR_SIDE = 37
private const val DATA = 108
private const val CORRECTION = 26

/** Level L with the first mask, both with the check that belongs to them. */
private const val FORMAT = 0b111011111000100

/** The dark modules by row and column. */
fun qrCode(text: String): List<List<Boolean>> {
    val modules = List(QR_SIDE) { arrayOfNulls<Boolean>(QR_SIDE) }
    fun rings(x: Int, y: Int, reach: Int, dark: (Int) -> Boolean) {
        for (down in -reach..reach) for (across in -reach..reach) {
            if (y + down in 0..<QR_SIDE && x + across in 0..<QR_SIDE) modules[y + down][x + across] = dark(maxOf(abs(down), abs(across)))
        }
    }
    for ((x, y) in listOf(3 to 3, QR_SIDE - 4 to 3, 3 to QR_SIDE - 4)) rings(x, y, 4) { it != 2 && it != 4 }
    rings(30, 30, 2) { it != 1 }
    for (at in 8..QR_SIDE - 9) {
        modules[6][at] = at % 2 == 0
        modules[at][6] = at % 2 == 0
    }
    for (bit in 0..14) {
        val dark = FORMAT shr bit and 1 == 1
        if (bit < 8) modules[8][QR_SIDE - 1 - bit] = dark else modules[QR_SIDE - 15 + bit][8] = dark
        when {
            bit < 6 -> modules[bit][8] = dark
            bit < 8 -> modules[bit + 1][8] = dark
            bit == 8 -> modules[8][7] = dark
            else -> modules[8][14 - bit] = dark
        }
    }
    modules[QR_SIDE - 8][8] = true

    val bits = codewords(text).joinToString("") { it.bits(8) }.iterator()
    ((QR_SIDE - 1 downTo 8 step 2) + listOf(5, 3, 1)).forEachIndexed { index, right ->
        for (y in if (index % 2 == 0) modules.indices.reversed() else modules.indices) for (x in listOf(right, right - 1)) {
            if (modules[y][x] == null) modules[y][x] = (bits.hasNext() && bits.next() == '1') != ((x + y) % 2 == 0)
        }
    }
    return modules.map { row -> row.map { it == true } }
}

private fun Int.bits(length: Int) = toString(2).padStart(length, '0')

private fun codewords(text: String): List<Int> {
    val bytes = text.encodeToByteArray().map { it.toInt() and 0xFF }
    val message = (4.bits(4) + bytes.size.bits(8) + bytes.joinToString("") { it.bits(8) } + 0.bits(4)).chunked(8).map { it.toInt(2) }
    val data = message + List(DATA - message.size) { if (it % 2 == 0) 0xEC else 0x11 }
    return data + correction(data)
}

/** What is left of [data] after dividing it by the product of all (x - 2^n), after Reed and Solomon. */
private fun correction(data: List<Int>): List<Int> {
    var divisor = listOf(1)
    var root = 1
    repeat(CORRECTION) {
        divisor = (divisor + 0).zip(listOf(0) + divisor) { a, b -> a xor times(b, root) }
        root = times(root, 2)
    }
    return data.fold(List(CORRECTION) { 0 }) { rest, byte ->
        val factor = byte xor rest.first()
        (rest.drop(1) + 0).zip(divisor.drop(1)) { a, b -> a xor times(b, factor) }
    }
}

/** In the field of 256 elements that QR codes use. */
private fun times(a: Int, b: Int): Int = (7 downTo 0).fold(0) { product, bit ->
    (product shl 1) xor (product shr 7) * 0x11D xor (b shr bit and 1) * a
}
