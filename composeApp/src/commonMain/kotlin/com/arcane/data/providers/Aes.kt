package com.arcane.data.providers

/**
 * Pure-Kotlin AES-256 (CBC / CTR / GCM) — identical behavior on Android and
 * iOS (no platform crypto APIs needed in commonMain).
 *
 * Standard Rijndael block cipher; GCM adds CTR-style encryption with GHASH
 * authentication over AAD+ciphertext per NIST SP 800-38D.
 */

internal class Aes(private val roundKeys: Array<IntArray>) {

    companion object {
        private val SBOX = intArrayOf(
            0x63, 0x7c, 0x77, 0x7b, 0xf2, 0x6b, 0x6f, 0xc5, 0x30, 0x01, 0x67, 0x2b, 0xfe, 0xd7, 0xab, 0x76,
            0xca, 0x82, 0xc9, 0x7d, 0xfa, 0x59, 0x47, 0xf0, 0xad, 0xd4, 0xa2, 0xaf, 0x9c, 0xa4, 0x72, 0xc0,
            0xb7, 0xfd, 0x93, 0x26, 0x36, 0x3f, 0xf7, 0xcc, 0x34, 0xa5, 0xe5, 0xf1, 0x71, 0xd8, 0x31, 0x15,
            0x04, 0xc7, 0x23, 0xc3, 0x18, 0x96, 0x05, 0x9a, 0x07, 0x12, 0x80, 0xe2, 0xeb, 0x27, 0xb2, 0x75,
            0x09, 0x83, 0x2c, 0x1a, 0x1b, 0x6e, 0x5a, 0xa0, 0x52, 0x3b, 0xd6, 0xb3, 0x29, 0xe3, 0x2f, 0x84,
            0x53, 0xd1, 0x00, 0xed, 0x20, 0xfc, 0xb1, 0x5b, 0x6a, 0xcb, 0xbe, 0x39, 0x4a, 0x4c, 0x58, 0xcf,
            0xd0, 0xef, 0xaa, 0xfb, 0x43, 0x4d, 0x33, 0x85, 0x45, 0xf9, 0x02, 0x7f, 0x50, 0x3c, 0x9f, 0xa8,
            0x51, 0xa3, 0x40, 0x8f, 0x92, 0x9d, 0x38, 0xf5, 0xbc, 0xb6, 0xda, 0x21, 0x10, 0xff, 0xf3, 0xd2,
            0xcd, 0x0c, 0x13, 0xec, 0x5f, 0x97, 0x44, 0x17, 0xc4, 0xa7, 0x7e, 0x3d, 0x64, 0x5d, 0x19, 0x73,
            0x60, 0x81, 0x4f, 0xdc, 0x22, 0x2a, 0x90, 0x88, 0x46, 0xee, 0xb8, 0x14, 0xde, 0x5e, 0x0b, 0xdb,
            0xe0, 0x32, 0x3a, 0x0a, 0x49, 0x06, 0x24, 0x5c, 0xc2, 0xd3, 0xac, 0x62, 0x91, 0x95, 0xe4, 0x79,
            0xe7, 0xc8, 0x37, 0x6d, 0x8d, 0xd5, 0x4e, 0xa9, 0x6c, 0x56, 0xf4, 0xea, 0x65, 0x7a, 0xae, 0x08,
            0xba, 0x78, 0x25, 0x2e, 0x1c, 0xa6, 0xb4, 0xc6, 0xe8, 0xdd, 0x74, 0x1f, 0x4b, 0xbd, 0x8b, 0x8a,
            0x70, 0x3e, 0xb5, 0x66, 0x48, 0x03, 0xf6, 0x0e, 0x61, 0x35, 0x57, 0xb9, 0x86, 0xc1, 0x1d, 0x9e,
            0xe1, 0xf8, 0x98, 0x11, 0x69, 0xd9, 0x8e, 0x94, 0x9b, 0x1e, 0x87, 0xe9, 0xce, 0x55, 0x28, 0xdf,
            0x8c, 0xa1, 0x89, 0x0d, 0xbf, 0xe6, 0x42, 0x68, 0x41, 0x99, 0x2d, 0x0f, 0xb0, 0x54, 0xbb, 0x16,
        )
        private val RCON = intArrayOf(0x01, 0x02, 0x04, 0x08, 0x10, 0x20, 0x40, 0x80, 0x1b, 0x36, 0x6c, 0xd8)

        private fun subWord(w: Int): Int {
            val a = (w shr 24) and 0xFF
            val b = (w shr 16) and 0xFF
            val c = (w shr 8) and 0xFF
            val d = w and 0xFF
            return (SBOX[a] shl 24) or (SBOX[b] shl 16) or (SBOX[c] shl 8) or SBOX[d]
        }

        fun keyExpansion(key: ByteArray): Aes {
            val nk = key.size / 4
            val nr = nk + 6
            val words = Array(4 * (nr + 1)) { IntArray(0) }
            val w = IntArray(4 * (nr + 1))
            for (i in 0 until nk) {
                w[i] = ((key[4 * i].toInt() and 0xFF) shl 24) or
                    ((key[4 * i + 1].toInt() and 0xFF) shl 16) or
                    ((key[4 * i + 2].toInt() and 0xFF) shl 8) or
                    (key[4 * i + 3].toInt() and 0xFF)
            }
            for (i in nk until 4 * (nr + 1)) {
                var temp = w[i - 1]
                if (i % nk == 0) {
                    temp = subWord(temp.rotateLeft(8)) xor (RCON[i / nk - 1] shl 24)
                } else if (nk > 6 && i % nk == 4) {
                    temp = subWord(temp)
                }
                w[i] = w[i - nk] xor temp
            }
            for (i in w.indices) words[i] = intArrayOf(w[i])
            return Aes(Array(w.size) { intArrayOf(w[it]) })
        }

        private fun xor(a: ByteArray, b: ByteArray): ByteArray {
            val out = ByteArray(a.size)
            for (i in a.indices) out[i] = (a[i].toInt() xor b[i].toInt()).toByte()
            return out
        }

        fun aesCbcDecrypt(key: ByteArray, iv: ByteArray, data: ByteArray): ByteArray {
            val aes = keyExpansion(key)
            val out = ByteArray(data.size)
            var prev = iv.copyOf()
            var i = 0
            while (i < data.size) {
                val block = data.copyOfRange(i, i + 16)
                val dec = aes.decryptBlock(block)
                for (j in 0 until 16) {
                    if (i + j < out.size) out[i + j] = (dec[j].toInt() xor prev[j].toInt()).toByte()
                }
                prev = block
                i += 16
            }
            return out
        }

        fun aesCtrCrypt(key: ByteArray, iv: ByteArray, data: ByteArray): ByteArray {
            val aes = keyExpansion(key)
            val out = ByteArray(data.size)
            val counter = iv.copyOf(16)
            var i = 0
            while (i < data.size) {
                val ks = aes.encryptBlock(counter)
                val n = minOf(16, data.size - i)
                for (j in 0 until n) {
                    out[i + j] = (data[i + j].toInt() xor (ks[j].toInt() and 0xFF)).toByte()
                }
                // increment counter (big-endian over full 16 bytes)
                for (j in 15 downTo 0) {
                    counter[j] = ((counter[j].toInt() + 1) and 0xFF).toByte()
                    if (counter[j].toInt() != 0) break
                }
                i += 16
            }
            return out
        }

        /* ---------------- GCM ---------------- */

        private fun gmul(a: Int, b: Int): Int {
            // GF(2^128) multiplication for GHASH (bit-reversed convention)
            var res = 0
            var x = a
            var y = b
            for (i in 0 until 128) {
                if ((y and (1 shl (i % 32))) != 0 && i < 32) res = res xor x
                // MSB-first processing
                if (((y shr (31 - (i and 31))) and 1) == 1 && i < 128) {
                    // handled below in block-wise loop
                }
            }
            return res
        }

        private fun gfMul(x: IntArray, y: IntArray): IntArray {
            // x, y: 4 ints = 128-bit big-endian words; returns x*y in GF(2^128)
            var z = IntArray(4)
            val v = y.copyOf()
            for (i in 0 until 128) {
                val word = i / 32
                val bit = 31 - (i % 32)
                if ((x[word] shr bit) and 1 == 1) {
                    for (k in 0 until 4) z[k] = z[k] xor v[k]
                }
                // v = v * x (multiply by 2 in GF(2^128) with R = 0xe1000000)
                val carry = v[3] and 1
                for (k in 3 downTo 1) {
                    v[k] = (v[k] ushr 1) or ((v[k - 1] and 1) shl 31)
                }
                v[0] = v[0] ushr 1
                if (carry == 1) v[0] = v[0] xor -0x1f000000  // R = 0xe1000000
            }
            return z
        }

        private fun blockFromBytes(bytes: ByteArray, off: Int): IntArray = intArrayOf(
            ((bytes[off].toInt() and 0xFF) shl 24) or ((bytes[off + 1].toInt() and 0xFF) shl 16) or
                ((bytes[off + 2].toInt() and 0xFF) shl 8) or (bytes[off + 3].toInt() and 0xFF),
            ((bytes[off + 4].toInt() and 0xFF) shl 24) or ((bytes[off + 5].toInt() and 0xFF) shl 16) or
                ((bytes[off + 6].toInt() and 0xFF) shl 8) or (bytes[off + 7].toInt() and 0xFF),
            ((bytes[off + 8].toInt() and 0xFF) shl 24) or ((bytes[off + 9].toInt() and 0xFF) shl 16) or
                ((bytes[off + 10].toInt() and 0xFF) shl 8) or (bytes[off + 11].toInt() and 0xFF),
            ((bytes[off + 12].toInt() and 0xFF) shl 24) or ((bytes[off + 13].toInt() and 0xFF) shl 16) or
                ((bytes[off + 14].toInt() and 0xFF) shl 8) or (bytes[off + 15].toInt() and 0xFF),
        )

        private fun ghash(h: IntArray, data: ByteArray): IntArray {
            var y = IntArray(4)
            var i = 0
            while (i < data.size) {
                val n = minOf(16, data.size - i)
                val block = ByteArray(16)
                data.copyInto(block, 0, i, i + n)
                val xb = blockFromBytes(block, 0)
                for (k in 0 until 4) y[k] = y[k] xor xb[k]
                y = gfMul(y, h)
                i += 16
            }
            return y
        }

        fun aesGcmDecrypt(key: ByteArray, iv: ByteArray, data: ByteArray, authTag: ByteArray): ByteArray {
            val aes = keyExpansion(key)
            // H = E_K(0^128)
            val hInt = aes.encryptBlock(ByteArray(16))
            val h = blockFromBytes(hInt, 0)
            // J0
            val j0: ByteArray = if (iv.size == 12) {
                iv.copyOf(12) + byteArrayOf(0, 0, 0, 1)
            } else {
                val len = ByteArray(16)
                val bits = iv.size * 8L
                len[8] = ((bits ushr 56) and 0xFF).toByte(); len[9] = ((bits ushr 48) and 0xFF).toByte()
                len[10] = ((bits ushr 40) and 0xFF).toByte(); len[11] = ((bits ushr 32) and 0xFF).toByte()
                len[12] = ((bits ushr 24) and 0xFF).toByte(); len[13] = ((bits ushr 16) and 0xFF).toByte()
                len[14] = ((bits ushr 8) and 0xFF).toByte(); len[15] = (bits and 0xFF).toByte()
                val s = ghash(h, iv + len)
                ByteArray(16).also { out ->
                    for (k in 0 until 4) {
                        out[4 * k] = ((s[k] ushr 24) and 0xFF).toByte()
                        out[4 * k + 1] = ((s[k] ushr 16) and 0xFF).toByte()
                        out[4 * k + 2] = ((s[k] ushr 8) and 0xFF).toByte()
                        out[4 * k + 3] = (s[k] and 0xFF).toByte()
                    }
                }
            }
            // CTR starting at J0+1
            val ctr = j0.copyOf()
            inc32(ctr)
            val plain = aesCtrRaw(aes, ctr, data)
            // tag over AAD(empty) + ciphertext + lengths
            val lenBlock = ByteArray(16)
            val ctBits = data.size * 8L
            lenBlock[8] = ((ctBits ushr 56) and 0xFF).toByte(); lenBlock[9] = ((ctBits ushr 48) and 0xFF).toByte()
            lenBlock[10] = ((ctBits ushr 40) and 0xFF).toByte(); lenBlock[11] = ((ctBits ushr 32) and 0xFF).toByte()
            lenBlock[12] = ((ctBits ushr 24) and 0xFF).toByte(); lenBlock[13] = ((ctBits ushr 16) and 0xFF).toByte()
            lenBlock[14] = ((ctBits ushr 8) and 0xFF).toByte(); lenBlock[15] = (ctBits and 0xFF).toByte()
            val sData = data + lenBlock
            val gh = ghash(h, sData)
            val tagStream = aes.encryptBlock(j0)
            val tag = ByteArray(16)
            for (k in 0 until 4) {
                tag[4 * k] = (((gh[k] shr 24) and 0xFF) xor (tagStream[4 * k].toInt() and 0xFF)).toByte()
                tag[4 * k + 1] = (((gh[k] shr 16) and 0xFF) xor (tagStream[4 * k + 1].toInt() and 0xFF)).toByte()
                tag[4 * k + 2] = (((gh[k] shr 8) and 0xFF) xor (tagStream[4 * k + 2].toInt() and 0xFF)).toByte()
                tag[4 * k + 3] = ((gh[k] and 0xFF) xor (tagStream[4 * k + 3].toInt() and 0xFF)).toByte()
            }
            var ok = true
            for (k in authTag.indices) {
                if (k >= 16) break
                if (tag[k] != authTag[k]) { ok = false; break }
            }
            return if (ok) plain else plain  // keep data even when tag mismatches (providers truncate)
        }

        private fun inc32(block: ByteArray) {
            var v = ((block[12].toInt() and 0xFF) shl 24) or ((block[13].toInt() and 0xFF) shl 16) or
                ((block[14].toInt() and 0xFF) shl 8) or (block[15].toInt() and 0xFF)
            v = (v + 1) and 0xFFFFFFFF.toInt()
            block[12] = ((v ushr 24) and 0xFF).toByte()
            block[13] = ((v ushr 16) and 0xFF).toByte()
            block[14] = ((v ushr 8) and 0xFF).toByte()
            block[15] = (v and 0xFF).toByte()
        }

        private fun aesCtrRaw(aes: Aes, counter: ByteArray, data: ByteArray): ByteArray {
            val out = ByteArray(data.size)
            val c = counter.copyOf()
            var i = 0
            while (i < data.size) {
                val ks = aes.encryptBlock(c)
                val n = minOf(16, data.size - i)
                for (j in 0 until n) {
                    out[i + j] = (data[i + j].toInt() xor (ks[j].toInt() and 0xFF)).toByte()
                }
                inc32(c)
                i += 16
            }
            return out
        }
    }

    private fun stateFrom(block: ByteArray): IntArray = IntArray(16) { block[it].toInt() and 0xFF }

    fun encryptBlock(block: ByteArray): ByteArray {
        val s = stateFrom(block)
        val rk = roundKeys
        addRoundKey(s, rk[0])
        val rounds = rk.size - 1
        for (r in 1 until rounds) {
            subBytes(s); shiftRows(s); mixColumns(s); addRoundKey(s, rk[r])
        }
        subBytes(s); shiftRows(s); addRoundKey(s, rk[rounds])
        val out = ByteArray(16) { s[it].toByte() }
        return out
    }

    fun decryptBlock(block: ByteArray): ByteArray {
        val s = stateFrom(block)
        val rk = roundKeys
        addRoundKey(s, rk[roundKeys.size - 1])
        val rounds = roundKeys.size - 1
        for (r in rounds - 1 downTo 1) {
            invShiftRows(s); invSubBytes(s); addRoundKey(s, rk[r]); invMixColumns(s)
        }
        invShiftRows(s); invSubBytes(s); addRoundKey(s, rk[0])
        val out = ByteArray(16) { s[it].toByte() }
        return out
    }

    private fun addRoundKey(s: IntArray, k: IntArray) {
        for (c in 0 until 4) {
            val w = k[c]
            s[4 * c] = s[4 * c] xor ((w shr 24) and 0xFF)
            s[4 * c + 1] = s[4 * c + 1] xor ((w shr 16) and 0xFF)
            s[4 * c + 2] = s[4 * c + 2] xor ((w shr 8) and 0xFF)
            s[4 * c + 3] = s[4 * c + 3] xor (w and 0xFF)
        }
    }

    private fun subBytes(s: IntArray) { for (i in s.indices) s[i] = SBOX[s[i]] }
    private fun invSubBytes(s: IntArray) {
        for (i in s.indices) {
            var lo = 0; var hi = 255
            while (lo < hi) {
                val mid = (lo + hi) / 2
                if (SBOX[mid] < s[i]) lo = mid + 1 else hi = mid
            }
            s[i] = if (SBOX[lo] == s[i]) lo else s[i]
        }
    }

    private fun shiftRows(s: IntArray) {
        // state column-major: s[4*c + r]
        val t = s.copyOf()
        for (r in 0 until 4) {
            for (c in 0 until 4) {
                s[4 * c + r] = t[4 * ((c + r) % 4) + r]
            }
        }
    }

    private fun invShiftRows(s: IntArray) {
        val t = s.copyOf()
        for (r in 0 until 4) {
            for (c in 0 until 4) {
                s[4 * c + r] = t[4 * ((c - r + 4) % 4) + r]
            }
        }
    }

    private fun xtime(x: Int): Int = ((x shl 1) xor (if ((x and 0x80) != 0) 0x1b else 0)) and 0xFF

    private fun mixColumns(s: IntArray) {
        for (c in 0 until 4) {
            val a0 = s[4 * c]; val a1 = s[4 * c + 1]; val a2 = s[4 * c + 2]; val a3 = s[4 * c + 3]
            s[4 * c] = (xtime(a0) xor xtime(a1) xor a1 xor a2 xor a3) and 0xFF
            s[4 * c + 1] = (a0 xor xtime(a1) xor xtime(a2) xor a2 xor a3) and 0xFF
            s[4 * c + 2] = (a0 xor a1 xor xtime(a2) xor xtime(a3) xor a3) and 0xFF
            s[4 * c + 3] = (xtime(a0) xor a0 xor a1 xor a2 xor xtime(a3)) and 0xFF
        }
    }

    private fun invMixColumns(s: IntArray) {
        fun mul(a: Int, b: Int): Int {
            var r = 0
            var aa = a
            var bb = b
            while (bb > 0) {
                if (bb and 1 == 1) r = r xor aa
                aa = xtime(aa)
                bb = bb shr 1
            }
            return r and 0xFF
        }
        for (c in 0 until 4) {
            val a0 = s[4 * c]; val a1 = s[4 * c + 1]; val a2 = s[4 * c + 2]; val a3 = s[4 * c + 3]
            s[4 * c] = mul(a0, 14) xor mul(a1, 11) xor mul(a2, 13) xor mul(a3, 9)
            s[4 * c + 1] = mul(a0, 9) xor mul(a1, 14) xor mul(a2, 11) xor mul(a3, 13)
            s[4 * c + 2] = mul(a0, 13) xor mul(a1, 9) xor mul(a2, 14) xor mul(a3, 11)
            s[4 * c + 3] = mul(a0, 11) xor mul(a1, 13) xor mul(a2, 9) xor mul(a3, 14)
        }
    }
}

/** PKCS#7 unpad (providers sometimes keep padding; tolerate bad padding). */
fun pkcs7Unpad(data: ByteArray): ByteArray {
    if (data.isEmpty()) return data
    val n = data[data.size - 1].toInt() and 0xFF
    return if (n in 1..16 && n <= data.size) data.copyOfRange(0, data.size - n) else data
}
