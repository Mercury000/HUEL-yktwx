package com.mercury.yktwx.data.life

import com.mercury.yktwx.data.SecureVault
import com.mercury.yktwx.data.StoredRecordJson
import com.mercury.yktwx.platform.PlatformContext
import com.mercury.yktwx.platform.PlatformLock
import com.mercury.yktwx.platform.withLock

/** One encrypted, checked atomic record binds credentials, region and pending operations to their owner. */
class HellobikeAccountStore internal constructor(private val records: LifeDeviceRecords) : HellobikeStore {
    constructor(context: PlatformContext) : this(SecureVault(context, "encrypted_hellobike", "yktwx.hellobike.aes.v1").let { vault ->
        object : LifeDeviceRecords {
            override fun read(key: String): kotlinx.serialization.json.JsonObject? {
                val existed = vault.contains(key)
                val value = vault.read(key)
                if (existed && value == null) throw HellobikeException("本机骑行记录无法读取，请重新登录并在哈啰核对订单", storageFailure = true)
                return value
            }
            override fun write(values: Map<String, String>) = vault.write(values)
            override fun remove(key: String) = vault.remove(key)
        }
    })
    private val lock = PlatformLock()
    override fun load(): HellobikeStoredState = lock.withLock {
        val data = records.read("state") ?: return HellobikeStoredState()
        try {
            return StoredRecordJson.decode<HellobikeStoredState>(data).also { value ->
                require(value.account == null || value.account.userGuid == value.ownerGuid && value.account.token.isNotBlank())
                require(value.sessions.isEmpty() || value.ownerGuid.isNotBlank())
                require(value.retainedSessions.keys.none(String::isBlank))
                require(value.cardPurchases.keys.none(String::isBlank))
                value.cardPurchases.values.forEach { purchase ->
                    require(purchase.orders.isNotEmpty() && purchase.orders.all { it.guid.isNotBlank() && it.orderId.isNotBlank() &&
                        HellobikeProtocol.money(it.amount) != null })
                }
                (value.retainedSessions.values + listOf(value.sessions)).forEach { sessions ->
                    require(sessions.map { it.sessionId }.distinct().size == sessions.size)
                    val knownRides = sessions.map { it.rideGuid }.filter(String::isNotBlank)
                    require(knownRides.distinct().size == knownRides.size)
                    // Cloud fields may be absent even in a successful page response.
                    // The local session identity binds persistence independently.
                    require(sessions.all { it.sessionId.isNotBlank() && (it.region == null || it.region.valid) })
                }
            }
        } catch (_: Exception) { throw HellobikeException("无法读取哈啰账号或骑行记录，请重新登录后核对订单", storageFailure = true) }
    }
    private fun write(value: HellobikeStoredState) = records.write(mapOf("state" to StoredRecordJson.encode(value).toString()))
    override fun saveClientId(clientId: String) = lock.withLock { require(clientId.isNotBlank()); write(load().copy(clientId = clientId)) }
    override fun saveRegion(region: HellobikeRegion) = lock.withLock { require(region.valid); write(load().copy(region = region)) }
    override fun saveAccount(account: HellobikeAccount) = lock.withLock {
        require(account.userGuid.isNotBlank() && account.token.isNotBlank() && account.phone.matches(Regex("1[0-9]{10}")))
        val old = load()
        val retained = if (old.ownerGuid.isNotBlank() && old.ownerGuid != account.userGuid)
            old.retainedSessions + (old.ownerGuid to old.sessions.filterNot { it.dismissible }) else old.retainedSessions
        write(old.copy(account = account, ownerGuid = account.userGuid, maskedPhone = account.maskedPhone,
            sessions = if (old.ownerGuid == account.userGuid) old.sessions else retained[account.userGuid].orEmpty(),
            retainedSessions = retained - account.userGuid))
    }
    override fun saveSessions(ownerGuid: String, sessions: List<HellobikeSession>) = lock.withLock {
        val old = load()
        if (ownerGuid.isBlank() || old.ownerGuid != ownerGuid || old.account?.let { it.userGuid != ownerGuid } == true)
            throw HellobikeException("哈啰骑行记录与账户不一致，请重新登录", storageFailure = true)
        write(old.copy(sessions = sessions))
    }
    override fun clearAccount() = lock.withLock { write(load().copy(account = null)) }
    override fun saveCardPurchase(ownerGuid: String, purchase: HellobikeCardPurchase?) = lock.withLock {
        val old = load()
        if (ownerGuid.isBlank() || old.ownerGuid != ownerGuid || old.account?.userGuid != ownerGuid)
            throw HellobikeException("购卡订单与账户不一致，请重新登录", storageFailure = true)
        write(old.copy(cardPurchases = if (purchase == null) old.cardPurchases - ownerGuid else old.cardPurchases + (ownerGuid to purchase)))
    }
    override fun removeAccount() = lock.withLock {
        // Explicit logout clears every owner and does not require decoding old records.
        write(HellobikeStoredState())
    }
    override fun recoverUnreadable(clientId: String) = lock.withLock {
        write(HellobikeStoredState(clientId = clientId, recoveryRequired = true))
    }
    override fun acknowledgeRecovery() = lock.withLock { write(load().copy(recoveryRequired = false)) }
}
