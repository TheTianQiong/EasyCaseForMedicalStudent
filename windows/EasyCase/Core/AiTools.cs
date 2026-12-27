using System.Drawing;
using System.Drawing.Imaging;
using System.Net.Http.Headers;
using System.Text;
using System.Text.Json.Nodes;

namespace EasyCase.Core;

/// <summary>Presets for optional online handwriting OCR (OpenAI-compatible vision chat/completions).</summary>
public static class OcrPresets
{
    public static readonly IReadOnlyList<AiPreset> All = new List<AiPreset>
    {
        new()
        {
            Id = "bailian-ocr", Name = "阿里云百炼 · Qwen-VL-OCR",
            BaseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1", Model = "qwen-vl-ocr-latest",
            Note = "阿里云百炼（DashScope）专用 OCR 模型，擅长中文印刷体与手写体、表格、票据等复杂版面；使用百炼 API Key。",
        },
        new()
        {
            Id = "bailian-vl", Name = "阿里云百炼 · Qwen-VL 通用",
            BaseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1", Model = "qwen-vl-max-latest",
            Note = "通用视觉理解模型，手写识别与版面理解较强、响应略慢；使用百炼 API Key。",
        },
        new()
        {
            Id = "deepseek-ocr", Name = "DeepSeek-OCR（第三方 / 自建）",
            BaseUrl = "", Model = "deepseek-ocr",
            Note = "DeepSeek-OCR 为开源模型，请在支持该模型的 OpenAI 兼容视觉服务或自建服务中填写 Base URL 与 API Key。",
        },
        new()
        {
            Id = "custom", Name = "自定义视觉 OCR（OpenAI 兼容）",
            BaseUrl = "", Model = "",
            Note = "任意兼容 /chat/completions 且支持 image_url 图片输入的视觉模型（如 Qwen-VL、GLM-4V、GPT-4o、DeepSeek-OCR 等）。",
        },
    };
}

/// <summary>Presets for voice input: Windows system dictation (no config) or OpenAI-compatible /audio/transcriptions.</summary>
public static class VoicePresets
{
    public static readonly IReadOnlyList<AiPreset> All = new List<AiPreset>
    {
        new()
        {
            Id = "system", Name = "系统语音识别（无需配置）", BaseUrl = "", Model = "",
            Note = "使用 Windows 系统中文语音识别（需要已安装中文(简体)语音识别语言包）；若不可用，可改用在线语音转写。",
        },
        new()
        {
            Id = "siliconflow", Name = "硅基流动 · SenseVoice",
            BaseUrl = "https://api.siliconflow.cn/v1", Model = "FunAudioLLM/SenseVoiceSmall",
            Note = "OpenAI 兼容 /audio/transcriptions 在线转写，中文识别效果好；需在硅基流动控制台申请 API Key。",
        },
        new()
        {
            Id = "custom", Name = "自定义语音转写（OpenAI 兼容）", BaseUrl = "", Model = "",
            Note = "任意兼容 POST /audio/transcriptions 的服务（如 OpenAI Whisper、本地 whisper 服务、其他厂商 ASR）。",
        },
    };
}

public static class Dictation
{
    /// <summary>Appends a dictated segment to an existing field value with a natural Chinese separator.</summary>
    public static string Append(string? current, string? addition)
    {
        var add = (addition ?? "").Trim();
        if (add.Length == 0) return current ?? "";
        var cur = (current ?? "").TrimEnd();
        if (cur.Length == 0) return add;
        var last = cur[^1];
        return "。；，、！？,.;!?：: \n\t".Contains(last) ? cur + add : cur + "，" + add;
    }
}

/// <summary>Online handwriting OCR via an OpenAI-compatible multimodal chat/completions endpoint.</summary>
public static class OnlineOcrClient
{
    private static readonly HttpClient Http = new() { Timeout = TimeSpan.FromSeconds(220) };

    private const string SystemPrompt =
        "你是医学文档文字识别（OCR）助手。请识别图片中的全部文字，按自然阅读顺序逐行输出纯文本。" +
        "保留医学术语、数字、单位、符号及阴性/阳性描述；不要总结、不要翻译、不要添加解释，不要输出 Markdown 代码块。" +
        "如果图片中有手写文字，请尽力辨认；无法确认的字用“□”代替。";

    private static string NormalizeEndpoint(string? baseUrl)
    {
        var b = AiClient.NormalizeBase(baseUrl);
        if (b.EndsWith("/audio/transcriptions", StringComparison.OrdinalIgnoreCase))
            b = b[..^"/audio/transcriptions".Length];
        return b;
    }

    /// <summary>Downscales an image to a compact JPEG (max side 1600 px, quality 85) before sending to the OCR service.</summary>
    public static byte[] PrepareJpeg(byte[] original, int maxSide = 1600)
    {
        using var input = new MemoryStream(original);
        using var src = Image.FromStream(input);
        var scale = Math.Min(1.0, (double)maxSide / Math.Max(src.Width, src.Height));
        var w = Math.Max(1, (int)Math.Round(src.Width * scale));
        var h = Math.Max(1, (int)Math.Round(src.Height * scale));
        using var bmp = new Bitmap(w, h);
        using (var g = Graphics.FromImage(bmp))
        {
            g.InterpolationMode = System.Drawing.Drawing2D.InterpolationMode.HighQualityBicubic;
            g.DrawImage(src, 0, 0, w, h);
        }
        var codec = ImageCodecInfo.GetImageEncoders().FirstOrDefault(c => c.FormatID == ImageFormat.Jpeg.Guid);
        var encParams = new EncoderParameters(1);
        encParams.Param[0] = new EncoderParameter(System.Drawing.Imaging.Encoder.Quality, 85L);
        using var output = new MemoryStream();
        if (codec is not null) bmp.Save(output, codec, encParams); else bmp.Save(output, ImageFormat.Jpeg);
        return output.ToArray();
    }

    public static async Task<string> RecognizeAsync(string? baseUrl, string? model, string? apiKey, byte[] jpegBytes, CancellationToken ct = default)
    {
        var endpoint = NormalizeEndpoint(baseUrl);
        if (endpoint.Length == 0) throw new AiException("在线 OCR 接口地址为空，请到「设置 → OCR 与语音输入」中填写。");
        var modelName = (model ?? "").Trim();
        if (modelName.Length == 0) throw new AiException("在线 OCR 模型名称为空，请到「设置 → OCR 与语音输入」中填写。");
        var key = (apiKey ?? "").Trim();
        if (key.Length == 0) throw new AiException("尚未配置在线 OCR API Key，请到「设置 → OCR 与语音输入」中填写。");

        var dataUrl = "data:image/jpeg;base64," + Convert.ToBase64String(jpegBytes);
        var content = new JsonArray
        {
            new JsonObject { ["type"] = "text", ["text"] = "请识别并输出这张图片中的全部文字，只返回识别出的文字。" },
            new JsonObject { ["type"] = "image_url", ["image_url"] = new JsonObject { ["url"] = dataUrl } },
        };
        var payload = new JsonObject
        {
            ["model"] = modelName,
            ["temperature"] = 0.0,
            ["stream"] = false,
            ["messages"] = new JsonArray
            {
                new JsonObject { ["role"] = "system", ["content"] = SystemPrompt },
                new JsonObject { ["role"] = "user", ["content"] = content },
            },
        };
        using var request = new HttpRequestMessage(HttpMethod.Post, endpoint + "/chat/completions");
        request.Headers.Authorization = new AuthenticationHeaderValue("Bearer", key);
        request.Content = new StringContent(payload.ToJsonString(), Encoding.UTF8, "application/json");

        HttpResponseMessage response;
        try { response = await Http.SendAsync(request, ct); }
        catch (OperationCanceledException) when (!ct.IsCancellationRequested) { throw new AiException("在线 OCR 请求超时，请稍后重试或更换服务。"); }
        catch (Exception e) when (e is not AiException) { throw new AiException($"无法连接在线 OCR 服务：{e.Message}。请检查网络与接口地址。"); }
        using (response)
        {
            var body = await response.Content.ReadAsStringAsync(ct);
            if (!response.IsSuccessStatusCode)
                throw new AiException($"在线 OCR 服务返回 HTTP {(int)response.StatusCode}：{ErrorText(body)}");
            var text = Clean(ExtractContent(body));
            if (text.Length == 0) throw new AiException("在线 OCR 未返回文字，请确认模型支持图片输入并重试。");
            return text;
        }
    }

    private static string ExtractContent(string body)
    {
        JsonObject? root;
        try { root = JsonNode.Parse(body) as JsonObject; }
        catch { root = null; }
        if (root is null) throw new AiException($"OCR 返回无法解析：{Shorten(body, 200)}");
        var contentNode = root["choices"]?.AsArray().FirstOrDefault()?["message"]?["content"];
        string? content = null;
        if (contentNode is JsonValue v && v.TryGetValue<string>(out var s)) content = s;
        else if (contentNode is JsonArray arr)
        {
            var parts = new List<string>();
            foreach (var item in arr)
            {
                if (item is JsonObject o && o["text"] is JsonValue tv && tv.TryGetValue<string>(out var t)) parts.Add(t);
            }
            content = string.Join("\n", parts);
        }
        if (string.IsNullOrWhiteSpace(content))
        {
            var err = root["error"] is JsonObject eo && eo["message"] is JsonValue ev && ev.TryGetValue<string>(out var em) ? em : null;
            throw new AiException(!string.IsNullOrWhiteSpace(err) ? $"在线 OCR 服务错误：{err}" : "在线 OCR 返回内容为空，请检查模型名称或稍后重试。");
        }
        return content;
    }

    private static string Clean(string raw)
    {
        var text = (raw ?? "").Trim();
        if (text.StartsWith("```", StringComparison.Ordinal))
        {
            text = System.Text.RegularExpressions.Regex.Replace(text, @"^```[a-zA-Z]*\s*", "");
            text = System.Text.RegularExpressions.Regex.Replace(text, @"\s*```$", "");
        }
        return text.Trim();
    }

    private static string ErrorText(string body)
    {
        string? parsed = null;
        try
        {
            var root = JsonNode.Parse(body) as JsonObject;
            parsed = root?["error"] switch
            {
                JsonObject err => err["message"]?.ToString(),
                JsonValue val => val.ToString(),
                _ => root?["message"]?.ToString(),
            };
        }
        catch { }
        if (!string.IsNullOrWhiteSpace(parsed)) return Shorten(parsed.Trim(), 300);
        var compact = string.Join(' ', body.Split((char[]?)null, StringSplitOptions.RemoveEmptyEntries)).Trim();
        return compact.Length == 0 ? "无响应内容" : Shorten(compact, 300);
    }

    private static string Shorten(string s, int max) => s.Length <= max ? s : s[..max];
}

/// <summary>Online speech-to-text via OpenAI-compatible POST /audio/transcriptions.</summary>
public static class VoiceClient
{
    private static readonly HttpClient Http = new() { Timeout = TimeSpan.FromSeconds(160) };

    private static string NormalizeEndpoint(string? baseUrl)
    {
        var b = AiClient.NormalizeBase(baseUrl);
        if (b.EndsWith("/audio/transcriptions", StringComparison.OrdinalIgnoreCase))
            b = b[..^"/audio/transcriptions".Length];
        return b;
    }

    public static async Task<string> TranscribeAsync(string? baseUrl, string? model, string? apiKey, byte[] audioBytes, string fileName, string mimeType, CancellationToken ct = default)
    {
        var endpoint = NormalizeEndpoint(baseUrl);
        if (endpoint.Length == 0) throw new AiException("语音转写接口地址为空，请到「设置 → OCR 与语音输入」中填写。");
        var modelName = (model ?? "").Trim();
        if (modelName.Length == 0) throw new AiException("语音转写模型名称为空，请到「设置 → OCR 与语音输入」中填写。");
        var key = (apiKey ?? "").Trim();
        if (key.Length == 0) throw new AiException("尚未配置语音转写 API Key，请到「设置 → OCR 与语音输入」中填写，或改用「系统语音识别」。");
        if (audioBytes.Length == 0) throw new AiException("录音为空，请重新录制。");

        using var form = new MultipartFormDataContent();
        var fileContent = new ByteArrayContent(audioBytes);
        fileContent.Headers.ContentType = new MediaTypeHeaderValue(mimeType);
        form.Add(fileContent, "file", fileName);
        form.Add(new StringContent(modelName), "model");
        form.Add(new StringContent("zh"), "language");
        form.Add(new StringContent("json"), "response_format");

        using var request = new HttpRequestMessage(HttpMethod.Post, endpoint + "/audio/transcriptions");
        request.Headers.Authorization = new AuthenticationHeaderValue("Bearer", key);
        request.Content = form;

        HttpResponseMessage response;
        try { response = await Http.SendAsync(request, ct); }
        catch (OperationCanceledException) when (!ct.IsCancellationRequested) { throw new AiException("语音转写请求超时，请稍后重试。"); }
        catch (Exception e) when (e is not AiException) { throw new AiException($"无法连接语音转写服务：{e.Message}。请检查网络与接口地址。"); }
        using (response)
        {
            var body = await response.Content.ReadAsStringAsync(ct);
            if (!response.IsSuccessStatusCode)
                throw new AiException($"语音转写服务返回 HTTP {(int)response.StatusCode}：{ErrorText(body)}");
            var text = ParseText(body);
            if (text.Length == 0) throw new AiException("语音转写返回内容为空，请重试或检查模型名称。");
            return text;
        }
    }

    private static string ParseText(string body)
    {
        JsonObject? root = null;
        try { root = JsonNode.Parse(body) as JsonObject; }
        catch { }
        string? text = null;
        if (root is not null)
        {
            if (root["text"] is JsonValue tv && tv.TryGetValue<string>(out var t)) text = t;
            else if (root["choices"]?.AsArray().FirstOrDefault()?["message"]?["content"] is JsonValue cv && cv.TryGetValue<string>(out var c)) text = c;
        }
        else text = body.Trim();
        if (string.IsNullOrWhiteSpace(text))
        {
            var err = root?["error"] is JsonObject eo && eo["message"] is JsonValue ev && ev.TryGetValue<string>(out var em) ? em : null;
            throw new AiException(!string.IsNullOrWhiteSpace(err) ? $"语音转写服务错误：{err}" : "语音转写返回内容为空，请重试或检查模型名称。");
        }
        return text.Trim().Trim('"');
    }

    private static string ErrorText(string body)
    {
        string? parsed = null;
        try
        {
            var root = JsonNode.Parse(body) as JsonObject;
            parsed = root?["error"] switch
            {
                JsonObject err => err["message"]?.ToString(),
                JsonValue val => val.ToString(),
                _ => root?["message"]?.ToString(),
            };
        }
        catch { }
        if (!string.IsNullOrWhiteSpace(parsed)) return parsed.Trim();
        var compact = string.Join(' ', body.Split((char[]?)null, StringSplitOptions.RemoveEmptyEntries)).Trim();
        return compact.Length == 0 ? "无响应内容" : compact;
    }
}
