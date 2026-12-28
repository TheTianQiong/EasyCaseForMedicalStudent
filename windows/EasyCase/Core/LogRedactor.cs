using System.Text.RegularExpressions;

namespace EasyCase.Core;

/// <summary>
/// Desensitizes log messages before they are written to disk or shown in the log viewer.
/// Mirrors Android's LogRedactor and is covered by CoreCheck.
/// </summary>
public static class LogRedactor
{
    private const RegexOptions Opt = RegexOptions.IgnoreCase | RegexOptions.CultureInvariant;

    private static readonly Regex AuthScheme = new(@"\b(Bearer|Basic|Token)\s+[A-Za-z0-9._~+/=\-]{6,}", Opt);
    private static readonly Regex AwsCredential = new(@"(AWS4-HMAC-SHA256[^\s,]*\s+Credential=)[^\s,;]+", Opt);
    private static readonly Regex UrlUserInfo = new(@"(https?://[^:/\s@]+):([^@/\s]+)@", Opt);
    private static readonly Regex QuerySecret = new(@"(?i)([?&](?:password|passwd|pwd|pass|token|access_token|refresh_token|secret|secret_key|api_key|apikey|access_key|ak|sk|sign|signature|auth|authorization|cookie|session|sas|key|x-amz-signature|x-amz-credential|x-amz-security-token|x-amz-date)=)([^&#\s]*)");
    private static readonly Regex JsonSecret = new(@"(?i)""([^""]{0,80}?(?:password|passwd|pwd|token|secret|api[_-]?key|apikey|access[_-]?key|secret[_-]?key|authorization|cookie|session|phone|mobile|tel|id[_-]?card|idcard|patient[_-]?name|patientname|real[_-]?name|realname|full[_-]?name|fullname|username|account|姓名|手机号?|电话|身份证|账号|密码|密钥|主诉|现病史|既往史|个人史|婚育史|家族史|体格检查|辅助检查|初步诊断|诊断依据|诊疗计划|病历内容|患者)[^""]{0,80}?)""\s*:\s*(""(?:[^""\\]|\\.)*""|[^,}\]]+)");
    private static readonly Regex KeyValueSecret = new(@"(?i)\b((?:[A-Za-z][A-Za-z0-9_.\-]{0,52})?(?:password|passwd|pwd|token|secret|api[_-]?key|apikey|access[_-]?key|secret[_-]?key|authorization|cookie|session|phone|mobile|id[_-]?card|idcard|patient[_-]?name|patientname|real[_-]?name|realname|full[_-]?name|fullname|username|account))\b\s*(?:=|:\s*)\s*(""(?:[^""\\]|\\.)*""|'(?:[^'\\]|\\.)*'|[^\s,;}&\]\}]+)");
    private static readonly Regex ChineseKeyValue = new(@"(姓名|手机号?|电话|身份证号?|账号|密码|密钥|主诉|现病史|既往史|个人史|婚育史|家族史|体格检查|辅助检查|初步诊断|诊断依据|诊疗计划|病历内容|患者)\s*[=:：]\s*([^\s,;，；]+)");
    private static readonly Regex Phone = new(@"(?<!\d)(?:\+?86[- ]?)?1[3-9]\d{9}(?!\d)");
    private static readonly Regex IdCard = new(@"(?<![0-9A-Za-z])[1-9]\d{5}(?:18|19|20)\d{2}(?:0[1-9]|1[0-2])(?:0[1-9]|[12]\d|3[01])\d{3}[\dXx](?![0-9A-Za-z])");
    private static readonly Regex Email = new(@"([A-Za-z0-9._%+-])[A-Za-z0-9._%+-]*@([A-Za-z0-9.-]+\.[A-Za-z]{2,})", RegexOptions.CultureInvariant);
    private static readonly Regex Jwt = new(@"\beyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]*\b", RegexOptions.CultureInvariant);
    private static readonly Regex PrefixedKey = new(@"(?i)\b(?:sk|ak|pk|rk)-[A-Za-z0-9_\-]{8,}\b");
    private static readonly Regex AwsKey = new(@"\bAKIA[0-9A-Z]{16}\b", RegexOptions.CultureInvariant);
    private static readonly Regex GithubToken = new(@"\b(?:ghp|gho|ghu|ghs|ghr)_[A-Za-z0-9]{20,}\b|\bgithub_pat_[A-Za-z0-9_]{20,}\b", RegexOptions.CultureInvariant);

    public static string Sanitize(string? raw, int maxLength = 2000)
    {
        if (string.IsNullOrEmpty(raw)) return "";
        var s = raw;
        s = AuthScheme.Replace(s, m => m.Groups[1].Value + " ***");
        s = AwsCredential.Replace(s, m => m.Groups[1].Value + "***");
        s = UrlUserInfo.Replace(s, m => m.Groups[1].Value + ":***@");
        s = QuerySecret.Replace(s, m => m.Groups[1].Value + "***");
        s = JsonSecret.Replace(s, m => "\"" + m.Groups[1].Value + "\":\"***\"");
        s = KeyValueSecret.Replace(s, m => m.Groups[1].Value + "=***");
        s = ChineseKeyValue.Replace(s, m => m.Groups[1].Value + "=***");
        s = Jwt.Replace(s, "***");
        s = PrefixedKey.Replace(s, "***");
        s = AwsKey.Replace(s, "***");
        s = GithubToken.Replace(s, "***");
        s = IdCard.Replace(s, "***");
        s = Phone.Replace(s, "***");
        s = Email.Replace(s, m => m.Groups[1].Value + "***@" + m.Groups[2].Value);
        s = s.Replace("\r\n", " ⏎ ").Replace("\n", " ⏎ ").Replace("\r", " ⏎ ").Replace("\t", " ");
        if (s.Length > maxLength) s = s[..maxLength] + $"…(已截断，原长 {s.Length})";
        return s;
    }

    /// <summary>Masks the middle of a long opaque identifier while keeping it distinguishable for debugging.</summary>
    public static string ShortId(string? value)
    {
        var v = value ?? "";
        if (v.Length == 0) return "";
        if (v.Length <= 8) return "***";
        return v[..4] + "…" + v[^4..];
    }
}
