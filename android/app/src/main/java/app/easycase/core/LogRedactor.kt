package app.easycase.core

/**
 * Desensitizes log messages before they are written to disk or shown in the log viewer.
 * Pure Kotlin (no Android APIs) so it can be covered by JVM unit tests.
 */
object LogRedactor {
    private val authScheme = Regex("""(?i)\b(Bearer|Basic|Token)\s+[A-Za-z0-9._~+/=\-]{6,}""")
    private val awsCredential = Regex("""(?i)(AWS4-HMAC-SHA256[^\s,]*\s+Credential=)[^\s,;]+""")
    private val urlUserInfo = Regex("""(https?://[^:/\s@]+):([^@/\s]+)@""")
    private val querySecret = Regex(
        """(?i)([?&](?:password|passwd|pwd|pass|token|access_token|refresh_token|secret|secret_key|api_key|apikey|access_key|ak|sk|sign|signature|auth|authorization|cookie|session|sas|key|x-amz-signature|x-amz-credential|x-amz-security-token|x-amz-date)=)([^&#\s]*)""",
    )
    private val jsonSecret = Regex(
        """(?i)"([^"]{0,80}?(?:password|passwd|pwd|token|secret|api[_-]?key|apikey|access[_-]?key|secret[_-]?key|authorization|cookie|session|phone|mobile|tel|id[_-]?card|idcard|patient[_-]?name|patientname|real[_-]?name|realname|full[_-]?name|fullname|username|account|姓名|手机号?|电话|身份证|账号|密码|密钥|主诉|现病史|既往史|个人史|婚育史|家族史|体格检查|辅助检查|初步诊断|诊断依据|诊疗计划|病历内容|患者)[^"]{0,80}?)"\s*:\s*("(?:[^"\\]|\\.)*"|[^,}\]]+)""",
    )
    private val keyValueSecret = Regex(
        """(?i)\b((?:[A-Za-z][A-Za-z0-9_.\-]{0,52})?(?:password|passwd|pwd|token|secret|api[_-]?key|apikey|access[_-]?key|secret[_-]?key|authorization|cookie|session|phone|mobile|id[_-]?card|idcard|patient[_-]?name|patientname|real[_-]?name|realname|full[_-]?name|fullname|username|account))\b\s*(?:=|:\s*)\s*("(?:[^"\\]|\\.)*"|'(?:[^'\\]|\\.)*'|[^\s,;}&\]\}]+)""",
    )
    private val chineseKeyValue = Regex(
        """(姓名|手机号?|电话|身份证号?|账号|密码|密钥|主诉|现病史|既往史|个人史|婚育史|家族史|体格检查|辅助检查|初步诊断|诊断依据|诊疗计划|病历内容|患者)\s*[=:：]\s*([^\s,;，；]+)""",
    )
    private val phone = Regex("""(?<!\d)(?:\+?86[- ]?)?1[3-9]\d{9}(?!\d)""")
    private val idCard = Regex("""(?<![0-9A-Za-z])[1-9]\d{5}(?:18|19|20)\d{2}(?:0[1-9]|1[0-2])(?:0[1-9]|[12]\d|3[01])\d{3}[\dXx](?![0-9A-Za-z])""")
    private val email = Regex("""([A-Za-z0-9._%+-])[A-Za-z0-9._%+-]*@([A-Za-z0-9.-]+\.[A-Za-z]{2,})""")
    private val jwt = Regex("""\beyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]*\b""")
    private val prefixedKey = Regex("""(?i)\b(?:sk|ak|pk|rk)-[A-Za-z0-9_\-]{8,}\b""")
    private val awsKey = Regex("""\bAKIA[0-9A-Z]{16}\b""")
    private val githubToken = Regex("""\b(?:ghp|gho|ghu|ghs|ghr)_[A-Za-z0-9]{20,}\b|\bgithub_pat_[A-Za-z0-9_]{20,}\b""")

    fun sanitize(raw: String?, maxLength: Int = 2000): String {
        if (raw.isNullOrEmpty()) return ""
        var s = raw
        s = authScheme.replace(s) { "${it.groupValues[1]} ***" }
        s = awsCredential.replace(s) { "${it.groupValues[1]}***" }
        s = urlUserInfo.replace(s) { "${it.groupValues[1]}:***@" }
        s = querySecret.replace(s) { "${it.groupValues[1]}***" }
        s = jsonSecret.replace(s) { "\"${it.groupValues[1]}\":\"***\"" }
        s = keyValueSecret.replace(s) { "${it.groupValues[1]}=***" }
        s = chineseKeyValue.replace(s) { "${it.groupValues[1]}=***" }
        s = jwt.replace(s, "***")
        s = prefixedKey.replace(s, "***")
        s = awsKey.replace(s, "***")
        s = githubToken.replace(s, "***")
        s = idCard.replace(s, "***")
        s = phone.replace(s, "***")
        s = email.replace(s) { "${it.groupValues[1]}***@${it.groupValues[2]}" }
        s = s.replace("\r\n", " ⏎ ").replace("\n", " ⏎ ").replace("\r", " ⏎ ").replace("\t", " ")
        if (s.length > maxLength) s = s.take(maxLength) + "…(已截断，原长 ${s.length})"
        return s
    }

    /** Masks the middle of a long opaque identifier while keeping it distinguishable for debugging. */
    fun shortId(value: String?): String {
        val v = value.orEmpty()
        if (v.isEmpty()) return ""
        if (v.length <= 8) return "***"
        return v.take(4) + "…" + v.takeLast(4)
    }
}
