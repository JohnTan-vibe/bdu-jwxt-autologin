package com.jwxt.express.core

/**
 * Formats Android `android.net.http.SslError` primary error codes into concise Chinese explanations.
 * Uses literal API constants so this helper remains pure JVM and directly unit-testable.
 */
object SslErrorFormatter {
    const val SSL_NOTYETVALID = 0
    const val SSL_EXPIRED = 1
    const val SSL_IDMISMATCH = 2
    const val SSL_UNTRUSTED = 3
    const val SSL_DATE_INVALID = 4
    const val SSL_INVALID = 5

    fun formatPrimaryError(primaryError: Int): String = when (primaryError) {
        SSL_NOTYETVALID -> "证书尚未生效（请检查设备时间）"
        SSL_EXPIRED -> "证书已过期"
        SSL_IDMISMATCH -> "证书域名不匹配"
        SSL_UNTRUSTED -> "证书签发机构不受信任（常见于校园网自签名证书）"
        SSL_DATE_INVALID -> "证书日期无效"
        SSL_INVALID -> "证书无效"
        else -> "未知 SSL 证书错误（代码 $primaryError）"
    }
}
