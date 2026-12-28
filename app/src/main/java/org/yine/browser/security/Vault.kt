package org.yine.browser.security

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import org.yine.browser.data.Address
import java.io.*
import java.net.URI
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class Login(val origin: String, val username: String, val password: CharArray) {
    fun clear() = password.fill('\u0000')
}

/** Only a scheme + canonical host + effective port can identify a login. */
fun secureOrigin(value: String): String? {
    val uri = URI(Address.web(value) ?: return null)
    if (uri.scheme != "https") return null
    val host = uri.host ?: return null
    return "https://" + host + if (uri.port == -1 || uri.port == 443) "" else ":${uri.port}"
}

fun generatePassword(): CharArray {
    val random = SecureRandom()
    val groups = listOf("ABCDEFGHJKLMNPQRSTUVWXYZ", "abcdefghijkmnopqrstuvwxyz", "23456789", "!@#%*-_=+?")
    val alphabet = groups.joinToString("")
    val result = CharArray(24) { i ->
        val chars = groups.getOrElse(i) { alphabet }
        chars[random.nextInt(chars.length)]
    }
    for (i in result.lastIndex downTo 1) {
        val j = random.nextInt(i + 1)
        val temp = result[i]
        result[i] = result[j]
        result[j] = temp
    }
    return result
}

internal object VaultFormat {
    const val MAX_ITEMS = 250
    const val MAX_SIZE = 2 * 1024 * 1024
    val header get() = "YINE-V1".toByteArray(Charsets.US_ASCII)

    private class Buffer : ByteArrayOutputStream() {
        fun wipe() { buf.fill(0); reset() }
    }

    fun encode(items: List<Login>): ByteArray {
        require(items.size <= MAX_ITEMS)
        val buffer = Buffer()
        try {
            DataOutputStream(buffer).use { writer ->
                writer.writeInt(items.size)
                for (item in items) {
                    require(item.password.size in 1..1024 && item.username.length <= 256)
                    require(item.origin == secureOrigin(item.origin) && item.origin.length <= 300)
                    writer.writeUTF(item.origin)
                    writer.writeUTF(item.username)
                    writer.writeInt(item.password.size)
                    item.password.forEach { writer.writeChar(it.code) }
                }
            }
            return buffer.toByteArray()
        } finally { buffer.wipe() }
    }

    fun decode(bytes: ByteArray): List<Login> = DataInputStream(ByteArrayInputStream(bytes)).use { reader ->
        val size = reader.readInt()
        require(size in 0..MAX_ITEMS)
        val records = List(size) {
            val origin = reader.readUTF()
            val name = reader.readUTF()
            val length = reader.readInt()
            require(origin.length <= 300 && origin == secureOrigin(origin) && name.length <= 256 && length in 1..1024)
            Login(origin, name, CharArray(length) { reader.readChar() })
        }
        require(reader.available() == 0)
        records
    }
}

/**
 * One authenticated Keystore operation per open or write. A missing/invalid key never
 * triggers replacement of an existing vault. No plaintext file, clipboard or SavedState.
 */
class Vault(private val activity: FragmentActivity) {
    private val file = AtomicFile(File(activity.noBackupFilesDir, "vault.bin"))
    private val alias = "org.yine.browser.passwords.v1"
    private val auth = BiometricManager.Authenticators.BIOMETRIC_STRONG or
        if (Build.VERSION.SDK_INT >= 30) BiometricManager.Authenticators.DEVICE_CREDENTIAL else 0
    private var prompt: BiometricPrompt? = null
    private var generation = 0
    var busy by mutableStateOf(false)
        private set
    var entries by mutableStateOf<List<Login>?>(null)
        private set
    var error by mutableStateOf("")
        private set
    val exists: Boolean get() = file.baseFile.exists() || File(file.baseFile.path + ".bak").exists()

    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        check(create && !exists)
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .setUserAuthenticationRequired(true)
        if (Build.VERSION.SDK_INT >= 30) {
            spec.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL)
        } else {
            spec.setInvalidatedByBiometricEnrollment(true)
        }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(spec.build())
            generateKey()
        }
    }

    fun lock() {
        generation++
        prompt?.cancelAuthentication()
        prompt = null
        busy = false
        entries?.forEach(Login::clear)
        entries = null
    }

    fun unlock() {
        if (busy || entries != null) return
        if (!exists) write(emptyList(), true)
        else authenticate("解锁密码保管器", {
            val payload = file.openRead().use { stream ->
                require(stream.channel.size() in 35L..VaultFormat.MAX_SIZE.toLong())
                stream.readBytes()
            }
            val header = VaultFormat.header
            require(payload.take(header.size).toByteArray().contentEquals(header))
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, payload, header.size, 12))
            val finish: (Cipher) -> Unit = { verified ->
                verified.updateAAD(header)
                val offset = header.size + 12
                val bytes = verified.doFinal(payload, offset, payload.size - offset)
                try { entries = VaultFormat.decode(bytes) } finally { bytes.fill(0) }
            }
            cipher to finish
        })
    }

    fun save(next: List<Login>, done: () -> Unit) {
        if (entries == null || busy) return
        write(next, false, done)
    }

    private fun write(next: List<Login>, create: Boolean, done: () -> Unit = {}) {
        authenticate(if (create) "创建本地密码库" else "确认更新密码库", {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key(create))
            require(cipher.iv.size == 12)
            val finish: (Cipher) -> Unit = { verified ->
                val header = VaultFormat.header
                verified.updateAAD(header)
                val bytes = VaultFormat.encode(next)
                val encrypted = try { verified.doFinal(bytes) } finally { bytes.fill(0) }
                val stream = file.startWrite()
                try {
                    stream.write(header)
                    stream.write(verified.iv)
                    stream.write(encrypted)
                    file.finishWrite(stream)
                } catch (failure: Exception) {
                    file.failWrite(stream)
                    throw failure
                }
                entries?.filterNot { it in next }?.forEach(Login::clear)
                entries = next
                done()
            }
            cipher to finish
        })
    }

    private fun authenticate(title: String, prepare: () -> Pair<Cipher, (Cipher) -> Unit>) {
        if (BiometricManager.from(activity).canAuthenticate(auth) != BiometricManager.BIOMETRIC_SUCCESS) {
            error = if (Build.VERSION.SDK_INT >= 30) "请先在系统设置中启用安全锁屏或强生物识别。"
                else "Android 8–10 需要先录入可用于加密的强生物识别。"
            return
        }
        val ticket = ++generation
        busy = true
        error = ""
        try {
            val (cipher, finish) = prepare()
            val info = BiometricPrompt.PromptInfo.Builder().setTitle(title)
                .setAllowedAuthenticators(auth)
            if (Build.VERSION.SDK_INT < 30) info.setNegativeButtonText("取消")
            val challenge = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity),
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationError(code: Int, reason: CharSequence) {
                        if (ticket != generation) return
                        busy = false
                        prompt = null
                        error = "未完成验证，密码库没有更改。"
                    }
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        if (ticket != generation) return
                        prompt = null
                        busy = false
                        try {
                            val verified = requireNotNull(result.cryptoObject?.cipher)
                            check(verified === cipher)
                            finish(verified)
                        } catch (_: Exception) {
                            error = "加密验证或本地读写失败，未重置密码库。"
                        }
                    }
                })
            prompt = challenge
            challenge.authenticate(info.build(), BiometricPrompt.CryptoObject(cipher))
        } catch (_: Exception) {
            busy = false
            prompt = null
            error = "无法访问系统密钥或密码库损坏。为保护数据，伊涅不会自动重置。"
        }
    }
}
