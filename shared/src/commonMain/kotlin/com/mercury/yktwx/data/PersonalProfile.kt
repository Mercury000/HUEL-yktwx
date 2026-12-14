package com.mercury.yktwx.data

import com.mercury.yktwx.platform.HttpRequest
import com.mercury.yktwx.platform.HttpTransport
import com.mercury.yktwx.platform.ParsedUrl
import com.mercury.yktwx.platform.PlatformIoException
import kotlinx.serialization.json.*

/** Keep only display fields. The full user response contains identity and contact data. */
class PersonalProfile(
    val name: String, val sno: String, val departmentName: String,
    val professionName: String, val avatarPath: String?, val mobile: String = "",
) {
    override fun toString() = "PersonalProfile([redacted])"
}

interface ProfileService {
    suspend fun profile(token: String): PersonalProfile
    suspend fun avatar(path: String): ByteArray?
    suspend fun homeIdentity(token: String, sno: String): HomeCardIdentity? = null
}

/** Resolved home-card information, separate from the official personal-detail fields. */
class HomeCardIdentity(val name: String, val sno: String, val thirdLevelDepartment: String, val fourthLevelDepartment: String) {
    override fun toString() = "HomeCardIdentity([redacted])"
}

class ProfileApi(private val client: HttpTransport,
    private val imageClient: HttpTransport) : ProfileService {
    private val http = PaymentHttp(client)
    override suspend fun profile(token: String): PersonalProfile {
        val data = http.json(http.request("/berserker-base/user", token)).objectValue("data")
        return parse(data)
    }
    override suspend fun homeIdentity(token: String, sno: String): HomeCardIdentity? {
        val data = http.json(http.request("/berserker-app/cardStyle", token)).objectValue("data")
        return parseHomeIdentity(data, sno)
    }
    override suspend fun avatar(path: String): ByteArray? {
        val safe = avatarPath(path) ?: return null
        try {
            val response = imageClient.execute(
                HttpRequest(
                    url = RechargeProtocol.SCHOOL + safe,
                    headers = mapOf("Accept" to "image/*"),
                    maxResponseBytes = 2_097_152,
                    acceptBody = ::isAvatarResponse,
                )
            )
            if (!isAvatarResponse(response.status, response.header("Content-Type"))) return null
            return response.bytes.takeIf { it.size in 1..2_097_152 }
        } catch (e: PlatformIoException) { throw NetworkFailure(cause = e) }
    }
    companion object {
        private fun isAvatarResponse(status: Int, contentType: String?) =
            status == 200 && contentType?.substringBefore(';') in setOf("image/png", "image/jpeg", "image/webp")

        internal fun parseHomeIdentity(data: JsonObject, sno: String): HomeCardIdentity? {
            if (sno.isBlank()) return null
            val identities = data.keys.iterator().asSequence().mapNotNull { account ->
                val raw = data.objectOrNull(account)?.scalarOrElement("model") as? String ?: return@mapNotNull null
                val model = runCatching { jsonArrayOf(raw) }.getOrNull() ?: return@mapNotNull null
                val fields = linkedMapOf<String, String>()
                for (i in 0 until model.size) {
                    val element = model.objectOrNull(i) ?: continue
                    if (element.stringOrDefault("type") != "text") continue
                    val prop = element.objectOrNull("prop") ?: continue
                    val code = prop.scalarOrElement("code") as? String ?: continue
                    if (code !in setOf("name", "sno", "thirdLevelDepartment", "fourthLevelDepartment")) continue
                    val value = prop.scalarOrElement("value") as? String ?: continue
                    // Ambiguous configured fields must not pick an arbitrary value.
                    if (fields.containsKey(code)) return@mapNotNull null
                    fields[code] = value
                }
                if (fields["sno"] != sno) return@mapNotNull null
                HomeCardIdentity(fields["name"].orEmpty(), sno, fields["thirdLevelDepartment"].orEmpty(), fields["fourthLevelDepartment"].orEmpty())
            }.toList()
            val distinct = identities.distinctBy { listOf(it.name, it.sno, it.thirdLevelDepartment, it.fourthLevelDepartment) }
            return distinct.singleOrNull()
        }

        internal fun parse(data: JsonObject): PersonalProfile {
            fun text(key: String) = (data.scalarOrElement(key) as? String).orEmpty()
            return PersonalProfile(text("name"), text("sno"), text("departmentName"), text("professionName"), avatarPath(text("avatar")), text("mobile"))
        }
        internal fun avatarPath(raw: String): String? = runCatching {
            if (raw.isBlank()) return null
            val base = ParsedUrl.parse(RechargeProtocol.SCHOOL)
            val uri = ParsedUrl.resolve(RechargeProtocol.SCHOOL, raw)
            val path = uri.rawPath
            if (uri.scheme != "https" || uri.host != base.host || uri.port !in setOf(0, 443) || uri.hasUserInfo || uri.fragment != null ||
                !path.startsWith("/minio/") || "/../" in path || "/./" in path || path.endsWith("/..") || path.endsWith("/.") ||
                "//" in path || "%" in path || uri.rawQuery != null) return null
            path
        }.getOrNull()
    }
}
