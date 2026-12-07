package dev.herdr.core.transport

import android.nfc.Tag
import android.nfc.tech.IsoDep
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.ECPublicKey
import java.security.interfaces.RSAPublicKey
import java.util.Base64

/**
 * ISO-7816 NFC PIV Smart Card (YubiKey / NIST SP 800-73) authentication driver for SSH.
 *
 * Implements:
 * - SELECT PIV Applet (AID `A0 00 00 03 08 00 00 10 00 01 00`)
 * - VERIFY PIN (`00 20 00 80 08 <8-byte 0xFF padded PIN>`)
 * - GET DATA (`00 CB 3F FF`) to read X.509 certificate in slot 9A / 9C / 9D / 9E and extract OpenSSH public key
 * - GENERAL AUTHENTICATE (`00 87 <alg> <slot>`) to sign SSH authentication challenges on-hardware
 */
object PivSmartCardManager {

    val PIV_AID: ByteArray = byteArrayOf(
        0xA0.toByte(), 0x00, 0x00, 0x03, 0x08, 0x00, 0x00, 0x10, 0x00, 0x01, 0x00,
    )

    enum class PivSlot(val slotId: Byte, val certTag: ByteArray, val label: String) {
        AUTH_9A(0x9A.toByte(), byteArrayOf(0x5F, 0xC1.toByte(), 0x05), "9A (Authentication)"),
        SIGN_9C(0x9C.toByte(), byteArrayOf(0x5F, 0xC1.toByte(), 0x0A), "9C (Digital Signature)"),
        KEY_MGMT_9D(0x9D.toByte(), byteArrayOf(0x5F, 0xC1.toByte(), 0x0B), "9D (Key Management)"),
        CARD_AUTH_9E(0x9E.toByte(), byteArrayOf(0x5F, 0xC1.toByte(), 0x01), "9E (Card Auth)"),
    }

    data class PivCardInfo(
        val slot: PivSlot,
        val algorithm: String,
        val subjectDn: String,
        val openSshPublicKey: String,
        val fingerprintSha256: String,
    )

    fun buildSelectPivApdu(): ByteArray = buildApdu(0x00, 0xA4, 0x04, 0x00, PIV_AID, le = 0x00)

    fun buildVerifyPinApdu(pin: String): ByteArray {
        val pinBytes = pin.toByteArray(Charsets.UTF_8)
        try {
            require(pinBytes.size in 4..8) { "PIV PIN must be 4-8 characters" }
            val padded = ByteArray(8) { idx -> if (idx < pinBytes.size) pinBytes[idx] else 0xFF.toByte() }
            return try {
                buildApdu(0x00, 0x20, 0x00, 0x80, padded)
            } finally {
                padded.fill(0)
            }
        } finally {
            pinBytes.fill(0)
        }
    }

    fun buildGetCertificateApdu(slot: PivSlot): ByteArray {
        // 5C <len> <tag>
        val data = byteArrayOf(0x5C, slot.certTag.size.toByte()) + slot.certTag
        return buildApdu(0x00, 0xCB, 0x3F, 0xFF, data, le = 0x00)
    }

    fun buildGeneralAuthenticateApdu(algorithmId: Byte, slot: PivSlot, digest: ByteArray): ByteArray {
        // Dynamic Authentication Template: 7C <len> [82 00] [81 <len> <digest>]
        val challengeTlv = encodeTlv(0x81, digest)
        val respReqTlv = byteArrayOf(0x82.toByte(), 0x00)
        val template = encodeTlv(0x7C, respReqTlv + challengeTlv)
        return buildApdu(0x00, 0x87, algorithmId.toInt() and 0xFF, slot.slotId.toInt() and 0xFF, template, le = 0x00)
    }

    /**
     * Connects to an Android NFC [Tag] via [IsoDep], selects PIV applet, reads X.509 cert in [slot],
     * and returns its OpenSSH public key & SHA-256 fingerprint.
     */
    fun readCardSlot(tag: Tag, slot: PivSlot = PivSlot.AUTH_9A): Result<PivCardInfo> = runCatching {
        val isoDep = IsoDep.get(tag) ?: error("NFC tag does not support ISO-DEP (ISO-7816)")
        isoDep.timeout = 8_000
        isoDep.connect()
        try {
            val selectResp = transceiveChained(isoDep, buildSelectPivApdu())
            checkSw(selectResp, "SELECT PIV")

            val certResp = transceiveChained(isoDep, buildGetCertificateApdu(slot))
            checkSw(certResp, "GET DATA ${slot.label}")

            val certDer = extractCertFromPivData(certResp.first)
                ?: error("No X.509 certificate found in PIV slot ${slot.label}")
            val cf = CertificateFactory.getInstance("X.509")
            val x509 = cf.generateCertificate(ByteArrayInputStream(certDer)) as X509Certificate
            val (algName, pubBlob) = encodePublicKeyBlob(x509)
            val openSsh = "$algName ${Base64.getEncoder().encodeToString(pubBlob)} piv-${slot.name.lowercase()}"
            val fp = EncryptedKeyStore.computeOpenSshSha256(pubBlob)
            PivCardInfo(
                slot = slot,
                algorithm = algName,
                subjectDn = x509.subjectX500Principal.name,
                openSshPublicKey = openSsh,
                fingerprintSha256 = fp,
            )
        } finally {
            runCatching { isoDep.close() }
        }
    }

    /**
     * Signs a SHA-256/SHA-384 challenge on the NFC PIV card using [pin] and [slot].
     */
    fun signChallenge(
        tag: Tag,
        pin: String,
        digest: ByteArray,
        slot: PivSlot = PivSlot.AUTH_9A,
        algorithmId: Byte = 0x11, // 0x11 = ECCP256, 0x14 = ECCP384, 0x07 = RSA2048
    ): Result<ByteArray> = runCatching {
        val isoDep = IsoDep.get(tag) ?: error("NFC tag does not support ISO-DEP")
        isoDep.timeout = 8_000
        isoDep.connect()
        try {
            checkSw(transceiveChained(isoDep, buildSelectPivApdu()), "SELECT PIV")
            checkSw(transceiveChained(isoDep, buildVerifyPinApdu(pin)), "VERIFY PIN")
            val authResp = transceiveChained(isoDep, buildGeneralAuthenticateApdu(algorithmId, slot, digest))
            checkSw(authResp, "GENERAL AUTHENTICATE")
            extractTlvValue(authResp.first, 0x82) ?: authResp.first
        } finally {
            runCatching { isoDep.close() }
        }
    }

    private fun transceiveChained(isoDep: IsoDep, apdu: ByteArray): Pair<ByteArray, Int> {
        val out = ByteArrayOutputStream()
        var resp = isoDep.transceive(apdu)
        while (true) {
            if (resp.size < 2) error("Short APDU response (${resp.size} bytes)")
            val sw1 = resp[resp.size - 2].toInt() and 0xFF
            val sw2 = resp[resp.size - 1].toInt() and 0xFF
            out.write(resp, 0, resp.size - 2)
            if (sw1 == 0x61) {
                // More bytes available -> GET RESPONSE (00 C0 00 00 <sw2>)
                resp = isoDep.transceive(byteArrayOf(0x00, 0xC0.toByte(), 0x00, 0x00, sw2.toByte()))
            } else {
                return out.toByteArray() to ((sw1 shl 8) or sw2)
            }
        }
    }

    private fun checkSw(resp: Pair<ByteArray, Int>, op: String) {
        if (resp.second != 0x9000) {
            error("$op failed with SW=0x${resp.second.toString(16).uppercase()}")
        }
    }

    internal fun extractCertFromPivData(pivData: ByteArray): ByteArray? {
        val inner = extractTlvValue(pivData, 0x53) ?: pivData
        return extractTlvValue(inner, 0x70)
    }

    internal fun extractTlvValue(data: ByteArray, targetTag: Int): ByteArray? {
        var i = 0
        while (i < data.size) {
            val tag = data[i++].toInt() and 0xFF
            if (i >= data.size) break
            var len = data[i++].toInt() and 0xFF
            if (len == 0x81 && i < data.size) {
                len = data[i++].toInt() and 0xFF
            } else if (len == 0x82 && i + 1 < data.size) {
                len = ((data[i].toInt() and 0xFF) shl 8) or (data[i + 1].toInt() and 0xFF)
                i += 2
            }
            if (i + len > data.size) break
            if (tag == targetTag) return data.copyOfRange(i, i + len)
            i += len
        }
        return null
    }

    private fun encodeTlv(tag: Int, value: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag)
        when {
            value.size < 0x80 -> out.write(value.size)
            value.size <= 0xFF -> { out.write(0x81); out.write(value.size) }
            else -> { out.write(0x82); out.write((value.size ushr 8) and 0xFF); out.write(value.size and 0xFF) }
        }
        out.write(value)
        return out.toByteArray()
    }

    private fun buildApdu(cla: Int, ins: Int, p1: Int, p2: Int, data: ByteArray, le: Int? = null): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(cla); out.write(ins); out.write(p1); out.write(p2)
        if (data.isNotEmpty()) {
            out.write(data.size)
            out.write(data)
        }
        if (le != null) out.write(le)
        return out.toByteArray()
    }

    private fun encodePublicKeyBlob(cert: X509Certificate): Pair<String, ByteArray> {
        val out = ByteArrayOutputStream()
        fun writeSshBytes(b: ByteArray) {
            val len = b.size
            out.write((len ushr 24) and 0xFF); out.write((len ushr 16) and 0xFF)
            out.write((len ushr 8) and 0xFF); out.write(len and 0xFF)
            out.write(b)
        }
        return when (val pub = cert.publicKey) {
            is ECPublicKey -> {
                val fieldBits = pub.params.order.bitLength()
                val curve = if (fieldBits > 300) "nistp384" else "nistp256"
                val alg = "ecdsa-sha2-$curve"
                val coordLen = if (fieldBits > 300) 48 else 32
                val x = fixedLength(pub.w.affineX.toByteArray(), coordLen)
                val y = fixedLength(pub.w.affineY.toByteArray(), coordLen)
                writeSshBytes(alg.toByteArray())
                writeSshBytes(curve.toByteArray())
                writeSshBytes(byteArrayOf(0x04) + x + y)
                alg to out.toByteArray()
            }
            is RSAPublicKey -> {
                val alg = "ssh-rsa"
                writeSshBytes(alg.toByteArray())
                writeSshBytes(pub.publicExponent.toByteArray())
                writeSshBytes(pub.modulus.toByteArray())
                alg to out.toByteArray()
            }
            else -> {
                val alg = pub.algorithm.lowercase()
                alg to pub.encoded
            }
        }
    }

    private fun fixedLength(raw: ByteArray, len: Int): ByteArray {
        if (raw.size == len) return raw
        val out = ByteArray(len)
        if (raw.size > len) {
            System.arraycopy(raw, raw.size - len, out, 0, len)
        } else {
            System.arraycopy(raw, 0, out, len - raw.size, raw.size)
        }
        return out
    }
}
