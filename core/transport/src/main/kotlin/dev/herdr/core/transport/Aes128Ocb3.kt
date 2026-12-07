package dev.herdr.core.transport

import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * Exact RFC 7253 AES-128-OCB3 (128-bit key, 12-byte nonce, 16-byte authentication tag)
 * used by Mosh's UDP State Synchronization Protocol (SSP).
 *
 * Verified against RFC 7253 Appendix A official test vectors in unit tests.
 */
class Aes128Ocb3(key16: ByteArray) {
    init {
        require(key16.size == 16) { "AES-128-OCB3 requires a 16-byte key, got ${key16.size}" }
    }

    private val keySpec = SecretKeySpec(key16.copyOf(), "AES")
    private val encCipher: Cipher = Cipher.getInstance("AES/ECB/NoPadding").apply {
        init(Cipher.ENCRYPT_MODE, keySpec)
    }
    private val decCipher: Cipher = Cipher.getInstance("AES/ECB/NoPadding").apply {
        init(Cipher.DECRYPT_MODE, keySpec)
    }

    private val lStar: ByteArray = aesEncryptBlock(ByteArray(16))
    private val lDollar: ByteArray = doubleBlock(lStar)
    private val lTable: Array<ByteArray> = Array(32) { ByteArray(16) }.also { table ->
        table[0] = doubleBlock(lDollar)
        for (i in 1 until table.size) {
            table[i] = doubleBlock(table[i - 1])
        }
    }

    /**
     * Encrypts [plaintext] with [nonce] (1..15 bytes; Mosh uses 12 bytes) and optional [aad].
     * Returns `ciphertext || 16-byte tag`.
     */
    @Synchronized
    fun encrypt(nonce: ByteArray, plaintext: ByteArray, aad: ByteArray = ByteArray(0)): ByteArray {
        require(nonce.size in 1..15) { "OCB3 nonce length must be 1..15 bytes" }
        val offset = initOffset(nonce)
        val checksum = ByteArray(16)
        val out = ByteArray(plaintext.size + TAG_LEN)

        val fullBlocks = plaintext.size / 16
        for (i in 1..fullBlocks) {
            xorInPlace(offset, lForIndex(i))
            val block = plaintext.copyOfRange((i - 1) * 16, i * 16)
            xorInPlace(checksum, block)
            val xored = xorBlocks(block, offset)
            val enc = aesEncryptBlock(xored)
            val cipherBlock = xorBlocks(enc, offset)
            System.arraycopy(cipherBlock, 0, out, (i - 1) * 16, 16)
        }

        val rem = plaintext.size % 16
        if (rem > 0) {
            xorInPlace(offset, lStar)
            val pad = aesEncryptBlock(offset)
            val pStar = plaintext.copyOfRange(fullBlocks * 16, plaintext.size)
            for (j in 0 until rem) {
                out[fullBlocks * 16 + j] = (pStar[j].toInt() xor pad[j].toInt()).toByte()
            }
            val paddedP = ByteArray(16)
            System.arraycopy(pStar, 0, paddedP, 0, rem)
            paddedP[rem] = 0x80.toByte()
            xorInPlace(checksum, paddedP)
        }

        val tagInput = xorBlocks(xorBlocks(checksum, offset), lDollar)
        val tag = xorBlocks(aesEncryptBlock(tagInput), hashAad(aad))
        System.arraycopy(tag, 0, out, plaintext.size, TAG_LEN)
        return out
    }

    /**
     * Decrypts [ciphertextWithTag] (`ciphertext || 16-byte tag`) and verifies the OCB3 tag.
     * Returns plaintext or null if authentication fails.
     */
    @Synchronized
    fun decrypt(nonce: ByteArray, ciphertextWithTag: ByteArray, aad: ByteArray = ByteArray(0)): ByteArray? {
        require(nonce.size in 1..15) { "OCB3 nonce length must be 1..15 bytes" }
        if (ciphertextWithTag.size < TAG_LEN) return null
        val ctLen = ciphertextWithTag.size - TAG_LEN
        val offset = initOffset(nonce)
        val checksum = ByteArray(16)
        val plain = ByteArray(ctLen)

        val fullBlocks = ctLen / 16
        for (i in 1..fullBlocks) {
            xorInPlace(offset, lForIndex(i))
            val cBlock = ciphertextWithTag.copyOfRange((i - 1) * 16, i * 16)
            val dec = aesDecryptBlock(xorBlocks(cBlock, offset))
            val pBlock = xorBlocks(dec, offset)
            System.arraycopy(pBlock, 0, plain, (i - 1) * 16, 16)
            xorInPlace(checksum, pBlock)
        }

        val rem = ctLen % 16
        if (rem > 0) {
            xorInPlace(offset, lStar)
            val pad = aesEncryptBlock(offset)
            val paddedP = ByteArray(16)
            for (j in 0 until rem) {
                val pByte = (ciphertextWithTag[fullBlocks * 16 + j].toInt() xor pad[j].toInt()).toByte()
                plain[fullBlocks * 16 + j] = pByte
                paddedP[j] = pByte
            }
            paddedP[rem] = 0x80.toByte()
            xorInPlace(checksum, paddedP)
        }

        val tagInput = xorBlocks(xorBlocks(checksum, offset), lDollar)
        val expectedTag = xorBlocks(aesEncryptBlock(tagInput), hashAad(aad))
        var diff = 0
        for (j in 0 until TAG_LEN) {
            diff = diff or (expectedTag[j].toInt() xor ciphertextWithTag[ctLen + j].toInt())
        }
        return if (diff == 0) plain else null
    }

    private fun initOffset(nonce: ByteArray): ByteArray {
        // Nonce = num2str(TAGLEN mod 128, 7) || zeros(120 - bitlen(N)) || 1 || N
        // Since TAGLEN = 128, TAGLEN mod 128 = 0.
        val padded = ByteArray(16)
        padded[15 - nonce.size] = 0x01
        System.arraycopy(nonce, 0, padded, 16 - nonce.size, nonce.size)

        val bottom = padded[15].toInt() and 0x3F
        padded[15] = (padded[15].toInt() and 0xC0).toByte()
        val kTop = aesEncryptBlock(padded)

        // Stretch = Ktop || (Ktop[1..64] xor Ktop[9..72]) (24 bytes)
        val stretch = ByteArray(24)
        System.arraycopy(kTop, 0, stretch, 0, 16)
        for (i in 0 until 8) {
            stretch[16 + i] = (kTop[i].toInt() xor kTop[i + 1].toInt()).toByte()
        }

        // Offset_0 = Stretch[1+bottom .. 128+bottom]
        val byteShift = bottom / 8
        val bitShift = bottom % 8
        val offset = ByteArray(16)
        if (bitShift == 0) {
            System.arraycopy(stretch, byteShift, offset, 0, 16)
        } else {
            for (i in 0 until 16) {
                val hi = (stretch[byteShift + i].toInt() and 0xFF) shl bitShift
                val lo = (stretch[byteShift + i + 1].toInt() and 0xFF) ushr (8 - bitShift)
                offset[i] = ((hi or lo) and 0xFF).toByte()
            }
        }
        return offset
    }

    private fun hashAad(aad: ByteArray): ByteArray {
        val sum = ByteArray(16)
        if (aad.isEmpty()) return sum
        val offset = ByteArray(16)
        val fullBlocks = aad.size / 16
        for (i in 1..fullBlocks) {
            xorInPlace(offset, lForIndex(i))
            val block = aad.copyOfRange((i - 1) * 16, i * 16)
            xorInPlace(sum, aesEncryptBlock(xorBlocks(block, offset)))
        }
        val rem = aad.size % 16
        if (rem > 0) {
            xorInPlace(offset, lStar)
            val padded = ByteArray(16)
            System.arraycopy(aad, fullBlocks * 16, padded, 0, rem)
            padded[rem] = 0x80.toByte()
            xorInPlace(sum, aesEncryptBlock(xorBlocks(padded, offset)))
        }
        return sum
    }

    private fun lForIndex(i: Int): ByteArray {
        val ntz = Integer.numberOfTrailingZeros(i)
        return lTable[ntz.coerceAtMost(lTable.lastIndex)]
    }

    private fun aesEncryptBlock(block: ByteArray): ByteArray = encCipher.doFinal(block)
    private fun aesDecryptBlock(block: ByteArray): ByteArray = decCipher.doFinal(block)

    companion object {
        const val TAG_LEN: Int = 16

        fun doubleBlock(block: ByteArray): ByteArray {
            val out = ByteArray(16)
            var carry = 0
            for (i in 15 downTo 0) {
                val v = block[i].toInt() and 0xFF
                out[i] = (((v shl 1) or carry) and 0xFF).toByte()
                carry = (v ushr 7) and 1
            }
            if (carry != 0) {
                out[15] = (out[15].toInt() xor 0x87).toByte()
            }
            return out
        }

        fun xorBlocks(a: ByteArray, b: ByteArray): ByteArray =
            ByteArray(16) { i -> (a[i].toInt() xor b[i].toInt()).toByte() }

        fun xorInPlace(dst: ByteArray, src: ByteArray) {
            for (i in 0 until 16) {
                dst[i] = (dst[i].toInt() xor src[i].toInt()).toByte()
            }
        }
    }
}
