package com.jwxt.express.core

import org.junit.Assert.assertTrue
import org.junit.Test

class SslErrorFormatterTest {

    @Test
    fun formatsKnownAndUnknownCodesInChinese() {
        assertTrue(SslErrorFormatter.formatPrimaryError(SslErrorFormatter.SSL_NOTYETVALID).contains("尚未生效"))
        assertTrue(SslErrorFormatter.formatPrimaryError(SslErrorFormatter.SSL_EXPIRED).contains("已过期"))
        assertTrue(SslErrorFormatter.formatPrimaryError(SslErrorFormatter.SSL_IDMISMATCH).contains("不匹配"))
        assertTrue(SslErrorFormatter.formatPrimaryError(SslErrorFormatter.SSL_UNTRUSTED).contains("不受信任"))
        assertTrue(SslErrorFormatter.formatPrimaryError(SslErrorFormatter.SSL_DATE_INVALID).contains("日期无效"))
        assertTrue(SslErrorFormatter.formatPrimaryError(SslErrorFormatter.SSL_INVALID).contains("无效"))
        assertTrue(SslErrorFormatter.formatPrimaryError(99).contains("99"))
    }
}
