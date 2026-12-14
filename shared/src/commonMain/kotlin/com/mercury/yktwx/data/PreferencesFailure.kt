package com.mercury.yktwx.data

import androidx.datastore.core.CorruptionException
import com.mercury.yktwx.platform.PlatformIoException
import com.mercury.yktwx.platform.platformStorageErrorDetail
import okio.IOException

enum class PreferencesFailureKind { Format, Record, Policy, Storage, Internal }

/** Only controlled descriptions reach the UI; parser errors can contain the entire stored JSON. */
data class PreferencesFailure(val kind: PreferencesFailureKind, val detail: String) {
    companion object {
        fun from(error: Exception): PreferencesFailure {
            val causes = generateSequence<Throwable>(error) { it.cause }.take(16).toList()
            causes.filterIsInstance<PreferencesDataException>().firstOrNull()?.let { return it.failure }
            platformStorageErrorDetail(error)?.let {
                return PreferencesFailure(PreferencesFailureKind.Storage, it)
            }
            if (error is CorruptionException) {
                return PreferencesFailure(
                    PreferencesFailureKind.Format,
                    "本机设置文件格式损坏，无法解析 app-preferences.json",
                )
            }
            val ioError = causes.firstOrNull { it is IOException || it is PlatformIoException }
            if (ioError != null) {
                return PreferencesFailure(
                    PreferencesFailureKind.Storage,
                    "本机设置文件读写失败（${ioError::class.simpleName ?: "null"}）",
                )
            }
            return PreferencesFailure(
                PreferencesFailureKind.Internal,
                "本机设置处理发生异常（${error::class.simpleName ?: "null"}）",
            )
        }
    }
}

internal class PreferencesDataException(val failure: PreferencesFailure, cause: Throwable? = null) :
    IllegalArgumentException(failure.detail, cause)

internal fun requirePreferences(condition: Boolean, kind: PreferencesFailureKind, detail: String) {
    if (!condition) throw PreferencesDataException(PreferencesFailure(kind, detail))
}

internal fun policyChannelLabel(key: String): String = when (key.substringAfterLast(':')) {
    "stable" -> "正式版"
    "beta" -> "测试版"
    else -> "本地"
}
