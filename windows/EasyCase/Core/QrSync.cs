using System.IO.Compression;
using System.Text;

namespace EasyCase.Core;

/// <summary>Compact non-secret settings payload encoded into the PC settings QR code (mirrors Android QrSync.kt).</summary>
public sealed class QrSettingsData
{
    public string Tm { get; set; } = ""; // theme mode
    public string Tc { get; set; } = ""; // theme color
    public string Ap { get; set; } = ""; // AI preset
    public string Au { get; set; } = ""; // AI base URL
    public string Am { get; set; } = ""; // AI model
    public double? At { get; set; } // AI temperature
    public string Uc { get; set; } = ""; // update channel
    public bool? Ac { get; set; } // auto check update
    public string Op { get; set; } = ""; // OCR preset
    public string Ou { get; set; } = ""; // OCR base URL
    public string Om { get; set; } = ""; // OCR model
    public string Vp { get; set; } = ""; // voice preset
    public string Vu { get; set; } = ""; // voice base URL
    public string Vm { get; set; } = ""; // voice model
    public string Sp { get; set; } = ""; // sync provider
    public string Wu { get; set; } = ""; // webdav url
    public string Wn { get; set; } = ""; // webdav username
    public string Wd { get; set; } = ""; // webdav remote dir
    public string Se { get; set; } = ""; // s3 endpoint
    public string Sr { get; set; } = ""; // s3 region
    public string Sb { get; set; } = ""; // s3 bucket
    public string Sx { get; set; } = ""; // s3 prefix
    public bool? Sl { get; set; } // s3 path style
    public bool? Rr { get; set; } // sync records
    public bool? Rs { get; set; } // sync settings
    public bool? Ra { get; set; } // auto sync
    public bool? Sk { get; set; } // sync recording of API keys
    public bool? Ru { get; set; } // sync AI usage stats
    public string Ak { get; set; } = ""; // AI API key (only when included)
    public string Ok { get; set; } = ""; // OCR API key
    public string Vk { get; set; } = ""; // voice API key
    public string Wp { get; set; } = ""; // WebDAV password
    public string Ka { get; set; } = ""; // S3 Access Key
    public string Ks { get; set; } = ""; // S3 Secret Key
}

public sealed class QrPayload
{
    public int V { get; set; } = 1;
    public string K { get; set; } = QrSync.Kind;
    public string T { get; set; } = "";
    public QrSettingsData S { get; set; } = new();
}

public static class QrSync
{
    public const string Prefix = "ECASE1:";
    public const string Kind = "easycase.settings";

    public static string Encode(QrPayload payload)
    {
        var json = AppJson.Serialize(payload);
        using var outMs = new MemoryStream();
        using (var gz = new GZipStream(outMs, CompressionLevel.SmallestSize, leaveOpen: true))
        {
            var bytes = Encoding.UTF8.GetBytes(json);
            gz.Write(bytes, 0, bytes.Length);
        }
        var b64 = Convert.ToBase64String(outMs.ToArray()).TrimEnd('=').Replace('+', '-').Replace('/', '_');
        return Prefix + b64;
    }

    public static QrPayload Decode(string? raw)
    {
        var text = (raw ?? "").Trim();
        if (!text.StartsWith(Prefix, StringComparison.Ordinal))
            throw new InvalidDataException($"这不是易病历的同步码（应以 {Prefix} 开头）");
        var b64 = text[Prefix.Length..].Trim().Replace('-', '+').Replace('_', '/');
        switch (b64.Length % 4)
        {
            case 2: b64 += "=="; break;
            case 3: b64 += "="; break;
            case 1: throw new InvalidDataException("同步码格式不正确，请重新生成后扫描");
        }
        byte[] compressed;
        try { compressed = Convert.FromBase64String(b64); }
        catch { throw new InvalidDataException("同步码格式不正确，请重新生成后扫描"); }
        string json;
        try
        {
            using var input = new MemoryStream(compressed);
            using var gz = new GZipStream(input, CompressionMode.Decompress);
            using var reader = new StreamReader(gz, Encoding.UTF8);
            json = reader.ReadToEnd();
        }
        catch { throw new InvalidDataException("同步码内容无法解压，可能已损坏"); }
        QrPayload? payload;
        try { payload = AppJson.Deserialize<QrPayload>(json); }
        catch { throw new InvalidDataException("同步码内容无法解析"); }
        if (payload is null) throw new InvalidDataException("同步码内容无法解析");
        if (payload.V != 1 || payload.K != Kind) throw new InvalidDataException("不支持的同步码版本，请升级应用后重试");
        return payload;
    }

    /// <summary>
    /// Builds the payload from the PC's current settings. When <paramref name="includeSecrets"/> is true (the
    /// default for one-scan phone setup) API keys and sync credentials are carried too; the QR stays hidden
    /// until the user explicitly reveals it. Pass false to omit every secret.
    /// </summary>
    public static QrPayload BuildFrom(
        AppSettings settings, SyncConfig sync,
        string aiKey = "", string ocrKey = "", string voiceKey = "", SyncSecrets? creds = null,
        bool includeSecrets = true)
    {
        creds ??= new SyncSecrets();
        return new QrPayload
        {
            T = RecordEngine.NowIso(),
            S = new QrSettingsData
            {
                Tm = settings.Theme,
                Tc = settings.ThemeColor,
                Ap = settings.PresetId,
                Au = settings.BaseUrl,
                Am = settings.Model,
                At = Math.Round(settings.Temperature, 2),
                Uc = settings.UpdateChannel,
                Ac = settings.AutoCheckUpdate,
                Op = settings.OcrPresetId,
                Ou = settings.OcrBaseUrl,
                Om = settings.OcrModel,
                Vp = settings.VoicePresetId,
                Vu = settings.VoiceBaseUrl,
                Vm = settings.VoiceModel,
                Sp = sync.Provider,
                Wu = sync.WebdavUrl,
                Wn = sync.WebdavUsername,
                Wd = sync.RemoteDir,
                Se = sync.S3Endpoint,
                Sr = sync.S3Region,
                Sb = sync.S3Bucket,
                Sx = sync.S3Prefix,
                Sl = sync.S3PathStyle,
                Rr = sync.SyncRecords,
                Rs = sync.SyncSettings,
                Ra = sync.AutoSync,
                Sk = sync.SyncApiKeys,
                Ru = sync.SyncAiUsage,
                Ak = includeSecrets ? aiKey : "",
                Ok = includeSecrets ? ocrKey : "",
                Vk = includeSecrets ? voiceKey : "",
                Wp = includeSecrets ? creds.WebdavPassword : "",
                Ka = includeSecrets ? creds.S3AccessKey : "",
                Ks = includeSecrets ? creds.S3SecretKey : "",
            },
        };
    }

    /// <summary>Renders a QR code PNG for the payload (requires the QRCoder package in the UI project).</summary>
    public static byte[] RenderQrPng(string payload, int pixelsPerModule = 8)
    {
        using var generator = new QRCoder.QRCodeGenerator();
        using var data = generator.CreateQrCode(payload, QRCoder.QRCodeGenerator.ECCLevel.L);
        var png = new QRCoder.PngByteQRCode(data);
        return png.GetGraphic(pixelsPerModule);
    }
}
