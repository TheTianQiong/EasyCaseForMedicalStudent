using System.Net.Http;
using System.Net.Http.Headers;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json.Nodes;

namespace EasyCase.Core;

// ---------------------------------------------------------------------------
// Pure merge / settings-resolution logic (mirrored from Android SyncClient.kt)
// ---------------------------------------------------------------------------

public sealed class RecordMergeResult
{
    public List<CaseRecord> Merged { get; set; } = new();
    public int PulledNew { get; set; }
    public int PulledUpdated { get; set; }
    public int PushedNew { get; set; }
    public int PushedUpdated { get; set; }
    public List<DeletedRecord> MergedDeleted { get; set; } = new();
    public int DeletedApplied { get; set; }
    public int RemoteDeletedRemoved { get; set; }
    public bool TombstonesChanged { get; set; }
    public bool RemoteChanged => PulledNew + PulledUpdated > 0;
    public bool LocalChanged => PushedNew + PushedUpdated > 0;
    public bool Changed => RemoteChanged || LocalChanged || DeletedApplied > 0 || RemoteDeletedRemoved > 0;
}

public static class SyncLogic
{
    public const string KindSettings = "easycase.sync.settings";
    public const string KindDeleted = "easycase.deleted";
    public const string RecordsFile = "records.json";
    public const string SettingsFile = "settings.json";
    public const string DeletedFile = "deleted.json";
    public const string AiUsageFile = "ai-usage.json";

    /// <summary>Merges local and remote records: newer updatedAt wins per id; nothing is deleted.</summary>
    public static RecordMergeResult MergeRecords(IReadOnlyList<CaseRecord> local, IReadOnlyList<CaseRecord> remote) =>
        MergeRecordsWithDeletions(local, remote, Array.Empty<DeletedRecord>(), Array.Empty<DeletedRecord>());

    /// <summary>
    /// Merges records together with deletion tombstones. A tombstone with deletedAt &gt;= record.updatedAt
    /// removes the record (and stays in the cloud so it is not downloaded again); a record edited/imported
    /// with updatedAt &gt; deletedAt wins and clears its tombstone.
    /// </summary>
    public static RecordMergeResult MergeRecordsWithDeletions(
        IReadOnlyList<CaseRecord> local,
        IReadOnlyList<CaseRecord> remote,
        IReadOnlyList<DeletedRecord> localDeleted,
        IReadOnlyList<DeletedRecord> remoteDeleted)
    {
        var tombstones = new Dictionary<string, DeletedRecord>(StringComparer.Ordinal);
        void AddTombstones(IReadOnlyList<DeletedRecord>? list)
        {
            if (list is null) return;
            foreach (var t in list)
            {
                if (t is null || string.IsNullOrWhiteSpace(t.Id)) continue;
                if (!tombstones.TryGetValue(t.Id, out var old) || string.CompareOrdinal(t.DeletedAt, old.DeletedAt) > 0)
                    tombstones[t.Id] = new DeletedRecord { Id = t.Id, DeletedAt = t.DeletedAt ?? "" };
            }
        }
        AddTombstones(localDeleted);
        AddTombstones(remoteDeleted);
        var deletedApplied = 0;
        var remoteDeletedRemoved = 0;
        List<CaseRecord> Filter(IReadOnlyList<CaseRecord> source, bool isLocal)
        {
            var output = new List<CaseRecord>();
            var seen = new HashSet<string>(StringComparer.Ordinal);
            foreach (var rec in source)
            {
                if (rec is null || string.IsNullOrWhiteSpace(rec.Id) || !seen.Add(rec.Id)) continue;
                if (tombstones.TryGetValue(rec.Id, out var tomb))
                {
                    if (string.CompareOrdinal(tomb.DeletedAt, rec.UpdatedAt ?? "") >= 0)
                    {
                        if (isLocal) deletedApplied++; else remoteDeletedRemoved++;
                        continue;
                    }
                    // Record was created/edited/imported after the deletion -> newer record wins.
                    tombstones.Remove(rec.Id);
                }
                output.Add(rec);
            }
            return output;
        }
        var left = Filter(local, true);
        var right = Filter(remote, false);
        var baseResult = MergeRecordsNoTombstones(left, right);
        foreach (var rec in baseResult.Merged) tombstones.Remove(rec.Id);
        var mergedDeleted = tombstones.Values.OrderByDescending(t => t.DeletedAt, StringComparer.Ordinal).ToList();
        Dictionary<string, string> Canonical(IReadOnlyList<DeletedRecord>? list)
        {
            var map = new Dictionary<string, string>(StringComparer.Ordinal);
            if (list is null) return map;
            foreach (var t in list)
            {
                if (t is null || string.IsNullOrWhiteSpace(t.Id)) continue;
                if (!map.TryGetValue(t.Id, out var old) || string.CompareOrdinal(t.DeletedAt ?? "", old) > 0)
                    map[t.Id] = t.DeletedAt ?? "";
            }
            return map;
        }
        var remoteCanon = Canonical(remoteDeleted);
        var mergedCanon = Canonical(mergedDeleted);
        var same = remoteCanon.Count == mergedCanon.Count &&
                   remoteCanon.All(kv => mergedCanon.TryGetValue(kv.Key, out var v) && v == kv.Value);
        return new RecordMergeResult
        {
            Merged = baseResult.Merged,
            PulledNew = baseResult.PulledNew,
            PulledUpdated = baseResult.PulledUpdated,
            PushedNew = baseResult.PushedNew,
            PushedUpdated = baseResult.PushedUpdated,
            MergedDeleted = mergedDeleted,
            DeletedApplied = deletedApplied,
            RemoteDeletedRemoved = remoteDeletedRemoved,
            TombstonesChanged = !same,
        };
    }

    private static RecordMergeResult MergeRecordsNoTombstones(IReadOnlyList<CaseRecord> local, IReadOnlyList<CaseRecord> remote)
    {
        var localMap = local.Where(r => !string.IsNullOrWhiteSpace(r.Id)).GroupBy(r => r.Id).ToDictionary(g => g.Key, g => g.First());
        var remoteMap = remote.Where(r => !string.IsNullOrWhiteSpace(r.Id)).GroupBy(r => r.Id).ToDictionary(g => g.Key, g => g.First());
        int pulledNew = 0, pulledUpdated = 0, pushedNew = 0, pushedUpdated = 0;
        var merged = new Dictionary<string, CaseRecord>();
        foreach (var (id, rec) in localMap)
        {
            if (!remoteMap.TryGetValue(id, out var other))
            {
                merged[id] = rec;
                pushedNew++;
            }
            else if (string.CompareOrdinal(rec.UpdatedAt, other.UpdatedAt) >= 0)
            {
                merged[id] = rec;
                if (string.CompareOrdinal(rec.UpdatedAt, other.UpdatedAt) > 0) pushedUpdated++;
            }
            else
            {
                merged[id] = other;
                pulledUpdated++;
            }
        }
        foreach (var (id, rec) in remoteMap)
        {
            if (!localMap.ContainsKey(id))
            {
                merged[id] = rec;
                pulledNew++;
            }
        }
        return new RecordMergeResult
        {
            Merged = merged.Values.OrderByDescending(r => r.UpdatedAt, StringComparer.Ordinal).ToList(),
            PulledNew = pulledNew,
            PulledUpdated = pulledUpdated,
            PushedNew = pushedNew,
            PushedUpdated = pushedUpdated,
        };
    }

    public sealed class SettingsResolution
    {
        public string Action { get; set; } = "一致"; // 上传 | 下载 | 一致
        public SyncSettingsDoc? ApplyRemote { get; set; }
        public SyncSettingsDoc? PushDoc { get; set; }
    }

    public static bool SettingsEqual(SyncableSettings a, SyncableSettings b) =>
        a.ThemeMode == b.ThemeMode && a.ThemeColor == b.ThemeColor && a.AiPresetId == b.AiPresetId &&
        a.AiBaseUrl == b.AiBaseUrl && a.AiModel == b.AiModel && Math.Abs(a.AiTemperature - b.AiTemperature) < 0.0001 &&
        a.UpdateChannel == b.UpdateChannel && a.AutoCheckUpdate == b.AutoCheckUpdate &&
        a.AiApiKey == b.AiApiKey && a.OcrApiKey == b.OcrApiKey && a.VoiceApiKey == b.VoiceApiKey &&
        a.ApiKeysIncluded == b.ApiKeysIncluded;

    public static SettingsResolution ResolveSettings(SyncableSettings local, string localUpdatedAt, SyncSettingsDoc? remote, string nowIso)
    {
        if (remote is not null && (string.IsNullOrWhiteSpace(localUpdatedAt) || string.CompareOrdinal(remote.UpdatedAt, localUpdatedAt) > 0))
        {
            if (!(string.IsNullOrWhiteSpace(remote.UpdatedAt) && !string.IsNullOrWhiteSpace(localUpdatedAt)))
                return new SettingsResolution { Action = "下载", ApplyRemote = remote };
        }
        var ts = string.IsNullOrWhiteSpace(localUpdatedAt) ? nowIso : localUpdatedAt;
        if (remote is not null && SettingsEqual(remote.Settings, local))
            return new SettingsResolution { Action = "一致" };
        return new SettingsResolution
        {
            Action = "上传",
            PushDoc = new SyncSettingsDoc { Kind = KindSettings, UpdatedAt = ts, Settings = local },
        };
    }
}

public sealed class SyncException : Exception
{
    public SyncException(string message) : base(message) { }
}

// ---------------------------------------------------------------------------
// Remote transport: WebDAV (Basic auth) / S3-compatible (AWS Signature V4)
// ---------------------------------------------------------------------------

public sealed class RemoteSyncClient
{
    private readonly SyncConfig _config;
    private readonly SyncSecrets _secrets;
    private readonly HttpClient _client;

    public RemoteSyncClient(SyncConfig config, SyncSecrets secrets)
    {
        _config = config;
        _secrets = secrets;
        var handler = new HttpClientHandler { AllowAutoRedirect = true };
        _client = new HttpClient(handler) { Timeout = TimeSpan.FromSeconds(90) };
    }

    public async Task<string?> GetTextAsync(string name)
    {
        return _config.Provider switch
        {
            "webdav" => await WebDavGetAsync(name),
            "s3" => await S3GetAsync(name),
            _ => throw new SyncException("尚未选择同步方式（WebDAV 或 S3）"),
        };
    }

    public async Task PutTextAsync(string name, string text)
    {
        switch (_config.Provider)
        {
            case "webdav": await WebDavPutAsync(name, text); break;
            case "s3": await S3PutAsync(name, text); break;
            default: throw new SyncException("尚未选择同步方式（WebDAV 或 S3）");
        }
    }

    public async Task TestConnectionAsync()
    {
        if (_config.Provider == "webdav")
        {
            await EnsureWebDavDirsAsync();
            await WebDavProbeAsync();
        }
        else if (_config.Provider == "s3")
        {
            await S3ProbeAsync();
        }
        else throw new SyncException("尚未选择同步方式（WebDAV 或 S3）");
    }

    // ------------------------------------------------------------- WebDAV

    private string WebDavBase()
    {
        var raw = (_config.WebdavUrl ?? "").Trim();
        if (raw.Length == 0) throw new SyncException("请填写 WebDAV 服务器地址");
        if (!raw.StartsWith("http://", StringComparison.OrdinalIgnoreCase) && !raw.StartsWith("https://", StringComparison.OrdinalIgnoreCase))
            raw = "https://" + raw;
        return raw.TrimEnd('/');
    }

    private List<string> WebDavDirs() =>
        (_config.RemoteDir ?? "").Split('/').Select(s => s.Trim()).Where(s => s.Length > 0 && s != "." && s != "..").ToList();

    private string WebDavAuth()
    {
        var raw = Encoding.UTF8.GetBytes($"{(_config.WebdavUsername ?? "").Trim()}:{_secrets.WebdavPassword}");
        return "Basic " + Convert.ToBase64String(raw);
    }

    private string WebDavUrl(string name)
    {
        var baseUrl = WebDavBase();
        var path = string.Join("/", WebDavDirs().Append(name));
        return path.Length == 0 ? baseUrl : baseUrl + "/" + path;
    }

    private static SyncException WebDavStatusError(int code, string body, string action)
    {
        var detail = string.Join(" ", (body ?? "").Trim().Split((char[]?)null, StringSplitOptions.RemoveEmptyEntries)).Trim();
        if (detail.Length > 160) detail = detail[..160];
        return code switch
        {
            401 => new SyncException("WebDAV 认证失败（401）：请检查用户名与密码"),
            403 => new SyncException("WebDAV 无权限（403）：请检查账号对目标目录的读写权限"),
            404 => new SyncException($"WebDAV 地址不存在（404）：{action}"),
            409 => new SyncException("WebDAV 目录不存在（409）：无法创建远程目录"),
            507 => new SyncException("WebDAV 存储空间不足（507）"),
            _ => new SyncException($"WebDAV 请求失败（HTTP {code}）{action}{(detail.Length > 0 ? "：" + detail : "")}"),
        };
    }

    private async Task EnsureWebDavDirsAsync()
    {
        var current = new StringBuilder(WebDavBase());
        foreach (var seg in WebDavDirs())
        {
            current.Append('/').Append(seg);
            using var req = new HttpRequestMessage(new HttpMethod("MKCOL"), current.ToString());
            req.Headers.TryAddWithoutValidation("Authorization", WebDavAuth());
            using var resp = await _client.SendAsync(req);
            var code = (int)resp.StatusCode;
            if (code < 200 || code > 299)
            {
                if (code is 405 or 301 or 302) continue;
                var body = await resp.Content.ReadAsStringAsync();
                throw WebDavStatusError(code, body, "创建远程目录失败");
            }
        }
    }

    private async Task WebDavPutAsync(string name, string text)
    {
        await EnsureWebDavDirsAsync();
        using var req = new HttpRequestMessage(HttpMethod.Put, WebDavUrl(name));
        req.Headers.TryAddWithoutValidation("Authorization", WebDavAuth());
        req.Content = new StringContent(text, Encoding.UTF8, "application/json");
        using var resp = await _client.SendAsync(req);
        if (!resp.IsSuccessStatusCode)
            throw WebDavStatusError((int)resp.StatusCode, await resp.Content.ReadAsStringAsync(), $"上传 {name} 失败");
    }

    private async Task<string?> WebDavGetAsync(string name)
    {
        using var req = new HttpRequestMessage(HttpMethod.Get, WebDavUrl(name));
        req.Headers.TryAddWithoutValidation("Authorization", WebDavAuth());
        using var resp = await _client.SendAsync(req);
        if ((int)resp.StatusCode == 404) return null;
        if (!resp.IsSuccessStatusCode)
            throw WebDavStatusError((int)resp.StatusCode, await resp.Content.ReadAsStringAsync(), $"下载 {name} 失败");
        return await resp.Content.ReadAsStringAsync();
    }

    private async Task WebDavProbeAsync()
    {
        const string probe = ".easycase-probe";
        var token = "easycase-ok-" + DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
        await WebDavPutAsync(probe, token);
        var got = await WebDavGetAsync(probe);
        if (got != token) throw new SyncException("WebDAV 读写校验失败：上传的内容与读回的不一致");
        using var req = new HttpRequestMessage(HttpMethod.Delete, WebDavUrl(probe));
        req.Headers.TryAddWithoutValidation("Authorization", WebDavAuth());
        using var resp = await _client.SendAsync(req);
        if (!resp.IsSuccessStatusCode && (int)resp.StatusCode != 404)
            throw WebDavStatusError((int)resp.StatusCode, await resp.Content.ReadAsStringAsync(), "删除测试文件失败");
    }

    // --------------------------------------------------------------- S3

    private sealed record S3Endpoint(string Scheme, string Host, int Port, string BasePath);
    private sealed record S3Target(string Url, string HostHeader, string CanonicalUri);

    private S3Endpoint S3EndpointInfo()
    {
        var raw = (_config.S3Endpoint ?? "").Trim();
        if (raw.Length == 0) throw new SyncException("请填写 S3 服务端点（Endpoint）");
        if (!raw.StartsWith("http://", StringComparison.OrdinalIgnoreCase) && !raw.StartsWith("https://", StringComparison.OrdinalIgnoreCase))
            raw = "https://" + raw;
        if (!Uri.TryCreate(raw, UriKind.Absolute, out var uri))
            throw new SyncException($"S3 服务端点格式不正确：{_config.S3Endpoint}");
        return new S3Endpoint(uri.Scheme, uri.Host, uri.Port, uri.AbsolutePath.TrimEnd('/'));
    }

    private string S3Key(string name)
    {
        var prefix = (_config.S3Prefix ?? "").Trim().Trim('/');
        return prefix.Length == 0 ? name : prefix + "/" + name;
    }

    private static string PercentEncode(string segment) =>
        Uri.EscapeDataString(segment).Replace("%7E", "~");

    private static string EncodeKeyPath(string key) => string.Join("/", key.Split('/').Select(PercentEncode));

    private S3Target S3TargetFor(string name)
    {
        var ep = S3EndpointInfo();
        var bucket = (_config.S3Bucket ?? "").Trim();
        if (bucket.Length == 0) throw new SyncException("请填写 S3 存储桶名称（Bucket）");
        var key = S3Key(name);
        var encodedKey = EncodeKeyPath(key);
        var defaultPort = (ep.Scheme == "https" && ep.Port == 443) || (ep.Scheme == "http" && ep.Port == 80);
        var isIp = System.Text.RegularExpressions.Regex.IsMatch(ep.Host, @"^\d{1,3}(\.\d{1,3}){3}$");
        string hostForUrl;
        string canonicalUri;
        if (_config.S3PathStyle || ep.Host == "localhost" || isIp)
        {
            hostForUrl = defaultPort ? ep.Host : $"{ep.Host}:{ep.Port}";
            canonicalUri = $"{ep.BasePath}/{PercentEncode(bucket)}/{encodedKey}";
        }
        else
        {
            var virtualHost = ep.Host.StartsWith(bucket + ".", StringComparison.OrdinalIgnoreCase) ? ep.Host : $"{bucket}.{ep.Host}";
            hostForUrl = defaultPort ? virtualHost : $"{virtualHost}:{ep.Port}";
            canonicalUri = $"{ep.BasePath}/{encodedKey}";
        }
        return new S3Target($"{ep.Scheme}://{hostForUrl}{canonicalUri}", hostForUrl, canonicalUri);
    }

    private static string Hex(byte[] bytes)
    {
        var sb = new StringBuilder(bytes.Length * 2);
        foreach (var b in bytes) sb.Append(b.ToString("x2"));
        return sb.ToString();
    }

    private static string Sha256Hex(byte[] data) => Hex(SHA256.HashData(data));

    private static byte[] HmacSha256(byte[] key, string data)
    {
        using var hmac = new HMACSHA256(key);
        return hmac.ComputeHash(Encoding.UTF8.GetBytes(data));
    }

    private async Task<HttpResponseMessage> S3SendAsync(HttpMethod method, string name, byte[]? body = null)
    {
        var accessKey = (_secrets.S3AccessKey ?? "").Trim();
        var secretKey = (_secrets.S3SecretKey ?? "").Trim();
        if (accessKey.Length == 0 || secretKey.Length == 0) throw new SyncException("请填写 S3 Access Key 与 Secret Key");
        var region = string.IsNullOrWhiteSpace(_config.S3Region) ? "us-east-1" : _config.S3Region.Trim();
        var target = S3TargetFor(name);
        var payloadHash = Sha256Hex(body ?? Array.Empty<byte>());
        var amzDate = DateTime.UtcNow.ToString("yyyyMMdd'T'HHmmss'Z'");
        var dateStamp = amzDate[..8];
        const string signedHeaders = "host;x-amz-content-sha256;x-amz-date";
        var canonicalHeaders = $"host:{target.HostHeader}\nx-amz-content-sha256:{payloadHash}\nx-amz-date:{amzDate}\n";
        var canonicalRequest = $"{method.Method}\n{target.CanonicalUri}\n\n{canonicalHeaders}\n{signedHeaders}\n{payloadHash}";
        var scope = $"{dateStamp}/{region}/s3/aws4_request";
        var stringToSign = $"AWS4-HMAC-SHA256\n{amzDate}\n{scope}\n{Sha256Hex(Encoding.UTF8.GetBytes(canonicalRequest))}";
        var kDate = HmacSha256(Encoding.UTF8.GetBytes("AWS4" + secretKey), dateStamp);
        var kRegion = HmacSha256(kDate, region);
        var kService = HmacSha256(kRegion, "s3");
        var kSigning = HmacSha256(kService, "aws4_request");
        var signature = Hex(HmacSha256(kSigning, stringToSign));
        var authorization = $"AWS4-HMAC-SHA256 Credential={accessKey}/{scope}, SignedHeaders={signedHeaders}, Signature={signature}";

        var req = new HttpRequestMessage(method, target.Url);
        req.Headers.Host = target.HostHeader;
        req.Headers.TryAddWithoutValidation("x-amz-date", amzDate);
        req.Headers.TryAddWithoutValidation("x-amz-content-sha256", payloadHash);
        req.Headers.TryAddWithoutValidation("Authorization", authorization);
        if (method == HttpMethod.Put) req.Content = new ByteArrayContent(body ?? Array.Empty<byte>()) { Headers = { ContentType = new MediaTypeHeaderValue("application/json") { CharSet = "utf-8" } } };
        return await _client.SendAsync(req);
    }

    private static SyncException S3StatusError(int code, string body, string action)
    {
        var detail = string.Join(" ", (body ?? "").Trim().Split((char[]?)null, StringSplitOptions.RemoveEmptyEntries)).Trim();
        if (detail.Length > 200) detail = detail[..200];
        return code switch
        {
            403 => new SyncException("S3 拒绝访问（403）：请检查 Access Key / Secret Key、区域（Region）、Bucket 与端点是否匹配"),
            404 => new SyncException($"S3 资源不存在（404）：{action}{(detail.Length > 0 ? "（" + detail + "）" : "")}"),
            400 => new SyncException($"S3 请求无效（400）：{action}{(detail.Length > 0 ? "（" + detail + "）" : "")}"),
            _ => new SyncException($"S3 请求失败（HTTP {code}）{action}{(detail.Length > 0 ? "：" + detail : "")}"),
        };
    }

    private async Task S3PutAsync(string name, string text)
    {
        using var resp = await S3SendAsync(HttpMethod.Put, name, Encoding.UTF8.GetBytes(text));
        if (!resp.IsSuccessStatusCode)
            throw S3StatusError((int)resp.StatusCode, await resp.Content.ReadAsStringAsync(), $"上传 {name} 失败");
    }

    private async Task<string?> S3GetAsync(string name)
    {
        using var resp = await S3SendAsync(HttpMethod.Get, name);
        if ((int)resp.StatusCode == 404) return null;
        if (!resp.IsSuccessStatusCode)
            throw S3StatusError((int)resp.StatusCode, await resp.Content.ReadAsStringAsync(), $"下载 {name} 失败");
        return await resp.Content.ReadAsStringAsync();
    }

    private async Task S3ProbeAsync()
    {
        const string probe = ".easycase-probe";
        var token = "easycase-ok-" + DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
        await S3PutAsync(probe, token);
        var got = await S3GetAsync(probe);
        if (got != token) throw new SyncException("S3 读写校验失败：上传的内容与读回的不一致");
        using var resp = await S3SendAsync(HttpMethod.Delete, probe);
        if (!resp.IsSuccessStatusCode && (int)resp.StatusCode != 404)
            throw S3StatusError((int)resp.StatusCode, await resp.Content.ReadAsStringAsync(), "删除测试文件失败");
    }
}

// ---------------------------------------------------------------------------
// Sync orchestration
// ---------------------------------------------------------------------------

public static class SyncService
{
    public static SyncableSettings CurrentSettings(AppSettings s, bool syncApiKeys = false, string aiKey = "", string ocrKey = "", string voiceKey = "") => new()
    {
        ThemeMode = s.Theme,
        ThemeColor = s.ThemeColor,
        AiPresetId = s.PresetId,
        AiBaseUrl = s.BaseUrl,
        AiModel = s.Model,
        AiTemperature = s.Temperature,
        UpdateChannel = s.UpdateChannel,
        AutoCheckUpdate = s.AutoCheckUpdate,
        AiApiKey = syncApiKeys ? aiKey : "",
        OcrApiKey = syncApiKeys ? ocrKey : "",
        VoiceApiKey = syncApiKeys ? voiceKey : "",
        ApiKeysIncluded = syncApiKeys && (!string.IsNullOrWhiteSpace(aiKey) || !string.IsNullOrWhiteSpace(ocrKey) || !string.IsNullOrWhiteSpace(voiceKey)),
    };

    public static List<CaseRecord> ParseRecords(string? text)
    {
        if (string.IsNullOrWhiteSpace(text)) return new List<CaseRecord>();
        try { return RecordEngine.ParseImport(text); }
        catch (SyncException) { throw; }
        catch (Exception e) { throw new SyncException("远端 records.json 解析失败：" + e.Message); }
    }

    public static List<DeletedRecord> ParseDeleted(string? text)
    {
        if (string.IsNullOrWhiteSpace(text)) return new List<DeletedRecord>();
        DeletedEnvelope? doc;
        try { doc = AppJson.Deserialize<DeletedEnvelope>(text); }
        catch (Exception e) { throw new SyncException("远端 deleted.json 解析失败：" + e.Message); }
        if (doc is null) return new List<DeletedRecord>();
        if (doc.Kind != SyncLogic.KindDeleted) throw new SyncException($"远端 deleted.json 类型不正确（kind={doc.Kind}）");
        return (doc.Deleted ?? new List<DeletedRecord>()).Where(d => d is not null && !string.IsNullOrWhiteSpace(d.Id)).ToList();
    }

    public static SyncSettingsDoc? ParseSettings(string? text)
    {
        if (string.IsNullOrWhiteSpace(text)) return null;
        SyncSettingsDoc? doc;
        try { doc = AppJson.Deserialize<SyncSettingsDoc>(text); }
        catch (Exception e) { throw new SyncException("远端 settings.json 解析失败：" + e.Message); }
        if (doc is null) return null;
        if (doc.Kind != SyncLogic.KindSettings) throw new SyncException($"远端 settings.json 类型不正确（kind={doc.Kind}）");
        return doc;
    }

    public static AiUsageSyncEnvelope ParseAiUsage(string? text)
    {
        if (string.IsNullOrWhiteSpace(text)) return new AiUsageSyncEnvelope();
        AiUsageSyncEnvelope? doc;
        try { doc = AppJson.Deserialize<AiUsageSyncEnvelope>(text); }
        catch (Exception e) { throw new SyncException($"远端 ai-usage.json 解析失败：{e.Message}"); }
        if (doc is null) throw new SyncException("远端 ai-usage.json 解析失败：格式不正确");
        if (!string.Equals(doc.Kind, AiUsage.KindAiUsage, StringComparison.Ordinal))
            throw new SyncException($"远端 ai-usage.json 类型不正确（kind={doc.Kind}）");
        doc.Devices = (doc.Devices ?? new List<AiUsageDevice>()).Where(d => d is not null && !string.IsNullOrWhiteSpace(d.Id)).ToList();
        return doc;
    }

    public static async Task<SyncRunResult> SyncAsync(SyncConfig config, SyncSecrets secrets, List<CaseRecord> localRecords, SyncableSettings localSettings, string localSettingsUpdatedAt, List<DeletedRecord>? localDeleted = null, AiUsageDoc? localAiUsage = null)
    {
        if (!config.SyncRecords && !config.SyncSettings && !config.SyncAiUsage) throw new SyncException("请至少勾选「同步病历」「同步设置」或「同步 AI 用量」");
        var remote = new RemoteSyncClient(config, secrets);
        List<CaseRecord>? merged = null;
        List<DeletedRecord>? mergedDeleted = null;
        int pulledNew = 0, pulledUpdated = 0, pushedNew = 0, pushedUpdated = 0;
        int deletedApplied = 0, remoteDeletedRemoved = 0;
        var recordsPushedFile = false;
        var deletedPushedFile = false;
        if (config.SyncRecords)
        {
            var remoteText = await remote.GetTextAsync(SyncLogic.RecordsFile);
            var remoteRecords = ParseRecords(remoteText);
            var remoteDeletedText = await remote.GetTextAsync(SyncLogic.DeletedFile);
            var remoteDeleted = ParseDeleted(remoteDeletedText);
            var merge = SyncLogic.MergeRecordsWithDeletions(localRecords, remoteRecords, localDeleted ?? new List<DeletedRecord>(), remoteDeleted);
            pulledNew = merge.PulledNew;
            pulledUpdated = merge.PulledUpdated;
            pushedNew = merge.PushedNew;
            pushedUpdated = merge.PushedUpdated;
            deletedApplied = merge.DeletedApplied;
            remoteDeletedRemoved = merge.RemoteDeletedRemoved;
            merged = merge.Merged;
            mergedDeleted = merge.MergedDeleted;
            if (remoteRecords.Count == 0 || merge.Changed || string.IsNullOrWhiteSpace(remoteText))
            {
                var envelope = new BackupEnvelope { Records = merge.Merged, ExportedAt = RecordEngine.NowIso() };
                await remote.PutTextAsync(SyncLogic.RecordsFile, AppJson.Serialize(envelope));
                recordsPushedFile = true;
            }
            if (merge.TombstonesChanged || (string.IsNullOrWhiteSpace(remoteDeletedText) && merge.MergedDeleted.Count > 0))
            {
                var doc = new DeletedEnvelope
                {
                    Kind = SyncLogic.KindDeleted,
                    UpdatedAt = RecordEngine.NowIso(),
                    Deleted = merge.MergedDeleted,
                };
                await remote.PutTextAsync(SyncLogic.DeletedFile, AppJson.Serialize(doc));
                deletedPushedFile = true;
            }
        }
        var action = "跳过";
        SyncableSettings? applied = null;
        var appliedAt = "";
        if (config.SyncSettings)
        {
            var remoteDoc = ParseSettings(await remote.GetTextAsync(SyncLogic.SettingsFile));
            var resolution = SyncLogic.ResolveSettings(localSettings, localSettingsUpdatedAt, remoteDoc, RecordEngine.NowIso());
            action = resolution.Action;
            if (resolution.ApplyRemote is not null)
            {
                applied = resolution.ApplyRemote.Settings;
                appliedAt = resolution.ApplyRemote.UpdatedAt;
            }
            else if (resolution.PushDoc is not null)
            {
                await remote.PutTextAsync(SyncLogic.SettingsFile, AppJson.Serialize(resolution.PushDoc));
            }
        }
        var parts = new List<string>();
        if (config.SyncRecords)
        {
            parts.Add($"病历：拉取新增 {pulledNew}、更新 {pulledUpdated}；上传新增 {pushedNew}、更新 {pushedUpdated}" + (recordsPushedFile ? "（已写入远端）" : "（远端已是最新）"));
            if (deletedApplied > 0 || remoteDeletedRemoved > 0 || deletedPushedFile)
                parts.Add($"删除状态：清理本地 {deletedApplied}、清理云端 {remoteDeletedRemoved}" + (deletedPushedFile ? "（删除记录已写入云端）" : ""));
        }
        if (config.SyncSettings) parts.Add("设置：" + action);
        AiUsageDoc? mergedAiUsage = null;
        var aiUsagePushed = false;
        if (config.SyncAiUsage && localAiUsage is not null)
        {
            var remoteUsageText = await remote.GetTextAsync(SyncLogic.AiUsageFile);
            var remoteUsage = ParseAiUsage(remoteUsageText);
            var mergedUsage = EasyCase.Core.AiUsage.MergeForSync(localAiUsage, remoteUsage.Devices, RecordEngine.NowIso());
            mergedAiUsage = mergedUsage;
            static Dictionary<string, AiUsageDevice> DeviceMap(IEnumerable<AiUsageDevice> list) =>
                list.Where(d => d is not null && !string.IsNullOrWhiteSpace(d.Id))
                    .GroupBy(d => d.Id, StringComparer.Ordinal)
                    .ToDictionary(g => g.Key, g => g.Last(), StringComparer.Ordinal)
                    .OrderBy(kv => kv.Key, StringComparer.Ordinal)
                    .ToDictionary(kv => kv.Key, kv => kv.Value, StringComparer.Ordinal);
            var remoteMap = DeviceMap(remoteUsage.Devices);
            var mergedMap = DeviceMap(mergedUsage.Devices.Values);
            if (string.IsNullOrWhiteSpace(remoteUsageText) || AppJson.Serialize(remoteMap) != AppJson.Serialize(mergedMap))
            {
                var envelope = new AiUsageSyncEnvelope
                {
                    Kind = AiUsage.KindAiUsage,
                    UpdatedAt = RecordEngine.NowIso(),
                    Devices = mergedUsage.Devices.Values.OrderBy(d => d.Id, StringComparer.Ordinal).ToList(),
                };
                await remote.PutTextAsync(SyncLogic.AiUsageFile, AppJson.Serialize(envelope));
                aiUsagePushed = true;
            }
            parts.Add($"AI 用量：汇总 {mergedUsage.Devices.Count} 台设备" + (aiUsagePushed ? "（已写入云端）" : "（云端已是最新）"));
        }
        return new SyncRunResult
        {
            Ok = true,
            Message = "同步完成 · " + string.Join("；", parts),
            PulledNew = pulledNew,
            PulledUpdated = pulledUpdated,
            PushedNew = pushedNew,
            PushedUpdated = pushedUpdated,
            DeletedApplied = deletedApplied,
            RemoteDeletedRemoved = remoteDeletedRemoved,
            TombstonesChanged = false,
            SettingsAction = action,
            MergedRecords = merged,
            MergedDeleted = mergedDeleted,
            AppliedSettings = applied,
            AppliedSettingsUpdatedAt = appliedAt,
            MergedAiUsage = mergedAiUsage,
        };
    }
    // -------------------------------------------------- online record management

    private static string EncodeBackup(IReadOnlyList<CaseRecord> records) =>
        AppJson.Serialize(new BackupEnvelope { Records = records.ToList(), ExportedAt = RecordEngine.NowIso() });

    private static string EncodeDeletedDoc(IReadOnlyList<DeletedRecord> deleted) =>
        AppJson.Serialize(new DeletedEnvelope { Kind = SyncLogic.KindDeleted, UpdatedAt = RecordEngine.NowIso(), Deleted = deleted.ToList() });

    private static RemoteSyncClient RequireOnlineClient(SyncConfig config, SyncSecrets secrets)
    {
        if (config.Provider != "webdav" && config.Provider != "s3")
            throw new SyncException("请先在同步与备份中选择并保存同步方式（WebDAV 或 S3）");
        return new RemoteSyncClient(config, secrets);
    }

    public static async Task<OnlineLoadResult> LoadOnlineAsync(SyncConfig config, SyncSecrets secrets, IReadOnlyList<CaseRecord> localRecords, IReadOnlyList<DeletedRecord> localDeleted)
    {
        var remote = RequireOnlineClient(config, secrets);
        var remoteRecords = ParseRecords(await remote.GetTextAsync(SyncLogic.RecordsFile));
        var remoteDeleted = ParseDeleted(await remote.GetTextAsync(SyncLogic.DeletedFile));
        return new OnlineLoadResult
        {
            RemoteRecords = remoteRecords,
            RemoteDeleted = remoteDeleted,
            Diff = OnlineRecordsLogic.Compare(localRecords, remoteRecords, localDeleted, remoteDeleted),
        };
    }

    public static async Task<OnlineOperationResult> UploadOnlineRecordAsync(SyncConfig config, SyncSecrets secrets, IReadOnlyList<CaseRecord> localRecords, IReadOnlyList<DeletedRecord> localDeleted, string recordId)
    {
        var record = localRecords.FirstOrDefault(r => r.Id == recordId)
            ?? throw new SyncException("本机未找到该病历，无法上传");
        var remote = RequireOnlineClient(config, secrets);
        var remoteRecords = ParseRecords(await remote.GetTextAsync(SyncLogic.RecordsFile));
        var remoteDeletedText = await remote.GetTextAsync(SyncLogic.DeletedFile);
        var remoteDeleted = ParseDeleted(remoteDeletedText);
        var uploaded = OnlineRecordsLogic.UploadRecord(remoteRecords, remoteDeleted, record);
        await remote.PutTextAsync(SyncLogic.RecordsFile, EncodeBackup(uploaded.Records));
        if (!SameDeleted(uploaded.Deleted, remoteDeleted) || (string.IsNullOrWhiteSpace(remoteDeletedText) && uploaded.Deleted.Count > 0))
            await remote.PutTextAsync(SyncLogic.DeletedFile, EncodeDeletedDoc(uploaded.Deleted));
        var newLocalDeleted = localDeleted.Where(t => t.Id != recordId).ToList();
        return new OnlineOperationResult
        {
            LocalRecords = null,
            LocalDeleted = newLocalDeleted,
            RemoteRecords = uploaded.Records,
            RemoteDeleted = uploaded.Deleted,
            Diff = OnlineRecordsLogic.Compare(localRecords, uploaded.Records, newLocalDeleted, uploaded.Deleted),
            Message = "已上传病历到云端存档",
        };
    }

    public static async Task<OnlineOperationResult> PullOnlineRecordAsync(SyncConfig config, SyncSecrets secrets, IReadOnlyList<CaseRecord> localRecords, IReadOnlyList<DeletedRecord> localDeleted, string recordId)
    {
        var remote = RequireOnlineClient(config, secrets);
        var remoteRecords = ParseRecords(await remote.GetTextAsync(SyncLogic.RecordsFile));
        var remoteDeleted = ParseDeleted(await remote.GetTextAsync(SyncLogic.DeletedFile));
        var cloud = OnlineRecordsLogic.FindActiveRemoteRecord(remoteRecords, remoteDeleted, recordId)
            ?? throw new SyncException("云端未找到该病历（可能已被删除），请刷新在线列表");
        var pulled = OnlineRecordsLogic.PullRecord(localRecords, localDeleted, cloud);
        return new OnlineOperationResult
        {
            LocalRecords = pulled.Records,
            LocalDeleted = pulled.Deleted,
            RemoteRecords = remoteRecords,
            RemoteDeleted = remoteDeleted,
            Diff = OnlineRecordsLogic.Compare(pulled.Records, remoteRecords, pulled.Deleted, remoteDeleted),
            Message = "已从云端拉取病历到本机",
        };
    }

    public static async Task<OnlineOperationResult> DeleteOnlineRecordAsync(SyncConfig config, SyncSecrets secrets, IReadOnlyList<CaseRecord> localRecords, IReadOnlyList<DeletedRecord> localDeleted, string recordId, string? nowIso = null)
    {
        var remote = RequireOnlineClient(config, secrets);
        var remoteRecords = ParseRecords(await remote.GetTextAsync(SyncLogic.RecordsFile));
        var remoteDeleted = ParseDeleted(await remote.GetTextAsync(SyncLogic.DeletedFile));
        var deleted = OnlineRecordsLogic.DeleteRecord(localRecords, remoteRecords, localDeleted, remoteDeleted, recordId, nowIso ?? RecordEngine.NowIso());
        // Write the tombstone first, then remove the record, so other devices cannot resurrect it mid-way.
        await remote.PutTextAsync(SyncLogic.DeletedFile, EncodeDeletedDoc(deleted.RemoteDeleted));
        await remote.PutTextAsync(SyncLogic.RecordsFile, EncodeBackup(deleted.RemoteRecords));
        return new OnlineOperationResult
        {
            LocalRecords = deleted.LocalRecords,
            LocalDeleted = deleted.LocalDeleted,
            RemoteRecords = deleted.RemoteRecords,
            RemoteDeleted = deleted.RemoteDeleted,
            Diff = OnlineRecordsLogic.Compare(deleted.LocalRecords, deleted.RemoteRecords, deleted.LocalDeleted, deleted.RemoteDeleted),
            Message = "已删除该病历（本机与云端均已清理，并写入删除记录）",
        };
    }

    private static bool SameDeleted(IReadOnlyList<DeletedRecord> a, IReadOnlyList<DeletedRecord> b)
    {
        if (a.Count != b.Count) return false;
        var map = OnlineRecordsLogic.LatestTombstones(b);
        foreach (var t in a)
        {
            if (!map.TryGetValue(t.Id, out var other) || string.CompareOrdinal(other.DeletedAt, t.DeletedAt) != 0) return false;
        }
        return true;
    }

}
