package dev.herdr.core.transport

import android.content.Context
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import com.jcraft.jsch.JSch
import com.jcraft.jsch.KeyPair
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID

/**
 * Hardware-backed Tink AEAD encrypted store for SSH keys, host profiles, and TOFU host-key pins.
 * Also provides local Ed25519 / RSA keypair generation with OpenSSH public key & SHA-256 fingerprint.
 */
class EncryptedKeyStore(
    private val context: Context,
    private val aeadOverride: Aead? = null,
) {

    @Serializable
    data class VaultState(
        val hosts: List<HostProfile> = emptyList(),
        val keys: List<SshKeyRecord> = emptyList(),
        val knownHosts: List<KnownHostPin> = emptyList(),
    )

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }
    private val vaultFile: File get() = File(context.filesDir, "hc_vault.enc")

    private val aead: Aead by lazy {
        aeadOverride ?: run {
            AeadConfig.register()
            val keysetHandle = AndroidKeysetManager.Builder()
                .withSharedPref(context, "hc_android_keyset", "hc_android_keyset_prefs")
                .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
                .withMasterKeyUri("android-keystore://hc_android_master_key")
                .build()
                .keysetHandle
            keysetHandle.getPrimitive(Aead::class.java)
        }
    }

    @Synchronized
    fun load(): VaultState {
        if (!vaultFile.exists()) return VaultState()
        return runCatching {
            val encrypted = vaultFile.readBytes()
            val plain = aead.decrypt(encrypted, ASSOCIATED_DATA)
            json.decodeFromString(VaultState.serializer(), plain.decodeToString())
        }.getOrDefault(VaultState())
    }

    @Synchronized
    fun save(state: VaultState) {
        val plain = json.encodeToString(state).toByteArray(Charsets.UTF_8)
        val encrypted = aead.encrypt(plain, ASSOCIATED_DATA)
        plain.fill(0)
        val tmp = File(context.filesDir, "hc_vault.enc.tmp")
        tmp.writeBytes(encrypted)
        runCatching {
            tmp.setReadable(false, false)
            tmp.setReadable(true, true)
            tmp.setWritable(false, false)
            tmp.setWritable(true, true)
        }
        if (!tmp.renameTo(vaultFile)) {
            vaultFile.writeBytes(encrypted)
            tmp.delete()
        }
    }

    companion object {
        private val ASSOCIATED_DATA = "hc-android-vault-v1".toByteArray(Charsets.UTF_8)

        fun generateKeyPair(
            name: String,
            algorithm: String = "ED25519",
            comment: String = "hc-android",
        ): SshKeyRecord {
            val upper = algorithm.uppercase()
            if (upper == "ED25519") {
                val ed = runCatching { generateEd25519OpenSsh(name, comment) }.getOrNull()
                if (ed != null) return ed
            }
            val jsch = JSch()
            val keyType = when (upper) {
                "RSA" -> KeyPair.RSA
                else -> KeyPair.ECDSA
            }
            val keySize = if (keyType == KeyPair.RSA) 3072 else 256
            val kp = KeyPair.genKeyPair(jsch, keyType, keySize)
            try {
                val privOut = ByteArrayOutputStream()
                val pubOut = ByteArrayOutputStream()
                kp.writePrivateKey(privOut)
                kp.writePublicKey(pubOut, comment)
                val pubStr = pubOut.toString(Charsets.UTF_8.name()).trim()
                val privStr = privOut.toString(Charsets.UTF_8.name())
                val fp = computeOpenSshSha256(kp.publicKeyBlob)
                return SshKeyRecord(
                    id = UUID.randomUUID().toString(),
                    name = name,
                    algorithm = if (keyType == KeyPair.RSA) "RSA" else "ECDSA",
                    publicKeyOpenSsh = pubStr,
                    privateKeyPem = privStr,
                    fingerprintSha256 = fp,
                )
            } finally {
                kp.dispose()
            }
        }

        private fun generateEd25519OpenSsh(name: String, comment: String): SshKeyRecord {
            val kpg = java.security.KeyPairGenerator.getInstance("Ed25519")
            val pair = kpg.generateKeyPair()
            // Extract raw 32-byte public and private keys from X.509 / PKCS#8 DER
            val pubDer = pair.public.encoded
            val rawPub = pubDer.copyOfRange(pubDer.size - 32, pubDer.size)
            val privDer = pair.private.encoded
            val rawSeed = privDer.copyOfRange(privDer.size - 32, privDer.size)
            val pubKeyBlob = buildSshWire {
                writeString("ssh-ed25519")
                writeBytes(rawPub)
            }
            val checkInt = java.security.SecureRandom().nextInt()
            val privSectionRaw = buildSshWire {
                writeInt(checkInt)
                writeInt(checkInt)
                writeString("ssh-ed25519")
                writeBytes(rawPub)
                writeBytes(rawSeed + rawPub)
                writeString(comment)
            }
            val padLen = (8 - (privSectionRaw.size % 8)) % 8
            val privSection = ByteArray(privSectionRaw.size + padLen).also { dst ->
                System.arraycopy(privSectionRaw, 0, dst, 0, privSectionRaw.size)
                for (i in 0 until padLen) dst[privSectionRaw.size + i] = (i + 1).toByte()
            }
            val openSshKey = ByteArrayOutputStream().apply {
                write("openssh-key-v1\u0000".toByteArray(Charsets.US_ASCII))
                write(buildSshWire {
                    writeString("none")
                    writeString("none")
                    writeBytes(ByteArray(0))
                    writeInt(1)
                    writeBytes(pubKeyBlob)
                    writeBytes(privSection)
                })
            }.toByteArray()

            val b64Priv = Base64.getMimeEncoder(70, byteArrayOf('\n'.code.toByte())).encodeToString(openSshKey)
            val pem = "-----BEGIN OPENSSH PRIVATE KEY-----\n$b64Priv\n-----END OPENSSH PRIVATE KEY-----\n"
            val pubLine = "ssh-ed25519 ${Base64.getEncoder().encodeToString(pubKeyBlob)} $comment"
            return SshKeyRecord(
                id = UUID.randomUUID().toString(),
                name = name,
                algorithm = "ED25519",
                publicKeyOpenSsh = pubLine,
                privateKeyPem = pem,
                fingerprintSha256 = computeOpenSshSha256(pubKeyBlob),
            )
        }

        private class SshWireBuilder {
            private val out = ByteArrayOutputStream()
            fun writeInt(v: Int) {
                out.write((v ushr 24) and 0xFF)
                out.write((v ushr 16) and 0xFF)
                out.write((v ushr 8) and 0xFF)
                out.write(v and 0xFF)
            }
            fun writeBytes(b: ByteArray) { writeInt(b.size); out.write(b) }
            fun writeString(s: String) = writeBytes(s.toByteArray(Charsets.UTF_8))
            fun toByteArray(): ByteArray = out.toByteArray()
        }

        private fun buildSshWire(block: SshWireBuilder.() -> Unit): ByteArray =
            SshWireBuilder().apply(block).toByteArray()

        fun computeOpenSshSha256(publicKeyBlob: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(publicKeyBlob)
            return "SHA256:" + Base64.getEncoder().encodeToString(digest).trimEnd('=')
        }
    }
}
