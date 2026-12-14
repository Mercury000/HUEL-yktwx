package com.mercury.yktwx.data

import com.mercury.yktwx.platform.PlatformContext
import com.mercury.yktwx.platform.PlatformLock
import com.mercury.yktwx.platform.SecureKeyValueStore
import com.mercury.yktwx.platform.createSecureKeyValueStore
import com.mercury.yktwx.platform.withLock
import kotlinx.serialization.json.JsonObject

interface Vault {
    fun credentials(): Credentials?
    fun session(): Session?
    fun saveCredentials(value: Credentials)
    fun saveSession(value: Session)
    fun saveAccount(credentials: Credentials, session: Session) {
        saveCredentials(credentials)
        saveSession(session)
    }
    fun clearSession()
    fun clear()
}

/** Hardware-backed encrypted KV vault (Android Keystore AES-GCM / iOS Keychain). */
class SecureVault internal constructor(
    private val store: SecureKeyValueStore,
) : Vault {
    constructor(
        context: PlatformContext,
        storageName: String = "encrypted_account",
        keyAlias: String = "yktwx.account.aes.v1",
    ) : this(createSecureKeyValueStore(context, storageName, keyAlias))

    private val lock = PlatformLock()

    internal fun contains(name: String): Boolean = lock.withLock { store.contains(name) }

    internal fun write(values: Map<String, String>) = lock.withLock {
        if (!store.writeStrings(values)) {
            throw YktException("无法加密保存账户，请检查设备安全设置")
        }
    }

    internal fun read(name: String): JsonObject? = lock.withLock {
        val raw = store.readString(name) ?: return@withLock null
        try {
            parseObject(raw)
        } catch (_: Exception) {
            store.remove(name)
            null
        }
    }

    override fun credentials() = decoded<StoredCredentials>("credentials")?.let { Credentials(it.username, it.password) }
    override fun session() = decoded<StoredSession>("session")?.let { Session(it.token, it.expires) }
    private inline fun <reified T> decoded(name: String): T? = read(name)?.let { json ->
        try { StoredRecordJson.decode<T>(json) }
        catch (_: Exception) { remove(name); null }
    }
    private fun credentialsJson(value: Credentials) = StoredRecordJson.encode(StoredCredentials(value.username, value.password)).toString()
    private fun sessionJson(value: Session) = StoredRecordJson.encode(StoredSession(value.accessToken, value.expiresAtMillis)).toString()
    override fun saveCredentials(value: Credentials) = write(mapOf("credentials" to credentialsJson(value)))
    override fun saveSession(value: Session) = write(mapOf("session" to sessionJson(value)))
    override fun saveAccount(credentials: Credentials, session: Session) =
        write(mapOf("credentials" to credentialsJson(credentials), "session" to sessionJson(session)))
    override fun clearSession() = lock.withLock { store.remove("session") }
    override fun clear() = lock.withLock { store.clear() }
    internal fun remove(name: String) = lock.withLock { store.remove(name) }
}
