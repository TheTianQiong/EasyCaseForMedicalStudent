using System.Net.Http.Headers;
using System.Text;
using System.Text.Json.Nodes;

namespace EasyCase.Core;

public sealed class AiException : Exception
{
    public AiException(string message) : base(message) { }
}

/// <summary>Minimal OpenAI-compatible chat client (non-streaming). Mirrors the Android client.</summary>
public static class AiClient
{
    private static readonly HttpClient Http = new() { Timeout = TimeSpan.FromSeconds(200) };

    public static string NormalizeBase(string? raw)
    {
        var value = (raw ?? "").Trim();
        if (value.Length == 0) return "";
        if (!value.StartsWith("http://", StringComparison.OrdinalIgnoreCase) &&
            !value.StartsWith("https://", StringComparison.OrdinalIgnoreCase))
            value = "https://" + value;
        value = value.TrimEnd('/');
        if (value.EndsWith("/chat/completions", StringComparison.OrdinalIgnoreCase))
            value = value[..^"/chat/completions".Length];
        return value;
    }

    public static async Task<string> ChatAsync(AppSettings settings, string? apiKey, IReadOnlyList<ChatTurn> messages,
        CancellationToken ct = default)
    {
        var key = (apiKey ?? "").Trim();
        if (key.Length == 0) throw new AiException("尚未配置 AI 服务 API Key，请到「设置 → AI 助手」中填写。");
        var baseUrl = NormalizeBase(settings.BaseUrl);
        if (baseUrl.Length == 0) throw new AiException("AI 接口地址为空，请到「设置 → AI 助手」中填写。");
        var model = (settings.Model ?? "").Trim();
        if (model.Length == 0) throw new AiException("模型名称为空，请到「设置 → AI 助手」中填写。");
        if (messages.Count == 0) throw new AiException("消息为空。");

        var messageArray = new JsonArray();
        foreach (var turn in messages)
            messageArray.Add(new JsonObject { ["role"] = turn.Role, ["content"] = turn.Content });
        var payload = new JsonObject
        {
            ["model"] = model,
            ["temperature"] = Math.Clamp(settings.Temperature, 0.0, 1.5),
            ["stream"] = false,
            ["messages"] = messageArray,
        };

        using var request = new HttpRequestMessage(HttpMethod.Post, baseUrl + "/chat/completions");
        request.Headers.Authorization = new AuthenticationHeaderValue("Bearer", key);
        request.Content = new StringContent(payload.ToJsonString(), Encoding.UTF8, "application/json");

        HttpResponseMessage response;
        try
        {
            response = await Http.SendAsync(request, ct);
        }
        catch (OperationCanceledException) when (!ct.IsCancellationRequested)
        {
            throw new AiException("AI 请求超时，请稍后重试或更换模型服务。");
        }
        catch (Exception e) when (e is not AiException)
        {
            throw new AiException($"无法连接 AI 服务：{e.Message}。请检查网络、接口地址或代理设置。");
        }

        using (response)
        {
            var body = await response.Content.ReadAsStringAsync(ct);
            if (!response.IsSuccessStatusCode)
                throw new AiException($"AI 接口返回 HTTP {(int)response.StatusCode}：{ErrorText(body)}");
            return ExtractContent(body);
        }
    }

    public static Task<string> TestAsync(AppSettings settings, string? apiKey, CancellationToken ct = default)
    {
        var copy = new AppSettings
        {
            PresetId = settings.PresetId, BaseUrl = settings.BaseUrl, Model = settings.Model,
            Temperature = 0.0, Theme = settings.Theme,
        };
        return ChatAsync(copy, apiKey, new List<ChatTurn>
        {
            new("system", "你是连接测试助手。"),
            new("user", "请只回复四个字：连接成功"),
        }, ct);
    }

    private static string ExtractContent(string body)
    {
        JsonObject? root;
        try { root = JsonNode.Parse(body) as JsonObject; }
        catch { root = null; }
        if (root is null) throw new AiException($"AI 返回无法解析：{Shorten(body, 200)}");
        var content = root["choices"]?.AsArray().FirstOrDefault()?["message"]?["content"];
        if (content is JsonValue v && v.TryGetValue<string>(out var text) && !string.IsNullOrWhiteSpace(text))
            return text;
        var err = root["error"] is JsonObject errObj ? errObj["message"]?.GetValue<string>() : null;
        throw new AiException(!string.IsNullOrWhiteSpace(err) ? $"AI 服务错误：{err}" : "AI 返回内容为空，请检查模型名称或稍后重试。");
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
