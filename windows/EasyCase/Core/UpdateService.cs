using System.Diagnostics;
using System.IO.Compression;
using System.Net.Http;
using System.Security.Cryptography;
using System.Text.Json;

namespace EasyCase.Core;

public sealed class UpdateDownload
{
    public string Url { get; set; } = "";
    public string Sha256 { get; set; } = "";
    public string Md5 { get; set; } = "";
    public long Size { get; set; }
    public string Label { get; set; } = "";
}

public sealed class UpdateInfo
{
    public bool UpdateAvailable { get; set; }
    public string Channel { get; set; } = "";
    public string LatestVersion { get; set; } = "";
    public long LatestBuild { get; set; }
    public bool ForceUpdate { get; set; }
    public string MinSupportedVersion { get; set; } = "";
    public string ReleaseDate { get; set; } = "";
    public string Notes { get; set; } = "";
    public UpdateDownload? Download { get; set; }
    public List<UpdateDownload> Downloads { get; set; } = new();

    public string LatestDisplay => LatestBuild > 0 ? $"{LatestVersion}({LatestBuild})" : LatestVersion;
}

/// <summary>
/// Release-Pages auto update: check (/api/v1/check) → download ZIP → verify SHA-256 → extract →
/// PowerShell script replaces the app folder after exit and relaunches.
/// </summary>
public static class UpdateService
{
    public const string ReleaseBase = "https://release.878624.xyz";
    public const string AppId = "easycase";
    public const string CurrentVersion = "0.4.14-beta";
    public const long CurrentBuild = 20261231002L;

    public static string DisplayVersion => $"{CurrentVersion}({CurrentBuild})";

    public const string GitHubRepo = "TheTianQiong/EasyCaseForMedicalStudent";
    private static readonly TimeSpan CheckTimeout = TimeSpan.FromSeconds(10);

    public static async Task<UpdateInfo> CheckAsync(string channel = "stable", CancellationToken ct = default)
    {
        var ch = channel == "beta" ? "beta" : "stable";
        Exception? primaryError = null;
        try
        {
            return await CheckReleaseApiAsync(ch, ct);
        }
        catch (OperationCanceledException) when (ct.IsCancellationRequested)
        {
            throw;
        }
        catch (Exception ex)
        {
            primaryError = ex;
            AppLog.Warn("Update", $"primary check failed, trying GitHub fallback: {ex.Message}");
        }
        try
        {
            return await CheckGitHubAsync(ch, ct);
        }
        catch (OperationCanceledException) when (ct.IsCancellationRequested)
        {
            throw;
        }
        catch (Exception ex)
        {
            AppLog.Warn("Update", $"github fallback failed: {ex.Message}");
            throw new InvalidOperationException(
                $"检查更新失败：无法连接更新服务（主源：{FriendlyError(primaryError)}；备用源：{FriendlyError(ex)}）。请检查网络后重试。", primaryError ?? ex);
        }
    }

    private static string FriendlyError(Exception? ex)
    {
        if (ex is null) return "未知错误";
        if (ex is TaskCanceledException or OperationCanceledException) return "连接超时";
        if (ex is HttpRequestException http) return http.StatusCode is { } code ? $"HTTP {(int)code}" : (http.Message.Length > 0 ? http.Message : "网络不可用");
        return ex.Message.Length > 60 ? ex.Message[..60] : ex.Message;
    }

    private static async Task<UpdateInfo> CheckReleaseApiAsync(string ch, CancellationToken ct)
    {
        var url = $"{ReleaseBase}/api/v1/check?app={AppId}&platform=windows&channel={ch}" +
                  $"&currentVersion={Uri.EscapeDataString(CurrentVersion)}&currentBuild={CurrentBuild}";
        using var http = new HttpClient { Timeout = CheckTimeout };
        http.DefaultRequestHeaders.UserAgent.ParseAdd("EasyCase/" + CurrentVersion);
        using var response = await http.GetAsync(url, ct);
        var text = await response.Content.ReadAsStringAsync(ct);
        if (!response.IsSuccessStatusCode)
            throw new InvalidOperationException($"更新服务返回 HTTP {(int)response.StatusCode}");
        using var doc = JsonDocument.Parse(text);
        var root = doc.RootElement;
        var info = new UpdateInfo
        {
            UpdateAvailable = root.TryGetProperty("updateAvailable", out var a) && a.ValueKind == JsonValueKind.True,
            Channel = root.TryGetProperty("channel", out var c) ? c.GetString() ?? ch : ch,
            LatestVersion = root.TryGetProperty("latestVersion", out var v) ? v.GetString() ?? "" : "",
            LatestBuild = root.TryGetProperty("latestBuild", out var b) && b.TryGetInt64(out var bv) ? bv : 0,
            ForceUpdate = root.TryGetProperty("forceUpdate", out var f) && f.ValueKind == JsonValueKind.True,
            MinSupportedVersion = root.TryGetProperty("minSupportedVersion", out var m) ? m.GetString() ?? "" : "",
            ReleaseDate = root.TryGetProperty("releaseDate", out var d) ? d.GetString() ?? "" : "",
            Notes = root.TryGetProperty("notes", out var n) ? n.GetString() ?? "" : "",
        };
        static UpdateDownload ParseDownload(JsonElement dl) => new()
        {
            Url = dl.TryGetProperty("url", out var u) ? u.GetString() ?? "" : "",
            Sha256 = dl.TryGetProperty("sha256", out var s) ? s.GetString() ?? "" : "",
            Md5 = dl.TryGetProperty("md5", out var md) ? md.GetString() ?? "" : "",
            Size = dl.TryGetProperty("size", out var size) && size.TryGetInt64(out var sv) ? sv : 0,
            Label = dl.TryGetProperty("label", out var l) ? l.GetString() ?? "" : "",
        };
        if (root.TryGetProperty("download", out var dlRoot) && dlRoot.ValueKind == JsonValueKind.Object)
        {
            var download = ParseDownload(dlRoot);
            info.Download = string.IsNullOrWhiteSpace(download.Url) ? null : download;
        }
        if (root.TryGetProperty("downloads", out var dls) && dls.ValueKind == JsonValueKind.Array)
        {
            foreach (var item in dls.EnumerateArray())
            {
                if (item.ValueKind != JsonValueKind.Object) continue;
                var download = ParseDownload(item);
                if (!string.IsNullOrWhiteSpace(download.Url)) info.Downloads.Add(download);
            }
        }
        if (info.Downloads.Count == 0 && info.Download is not null) info.Downloads.Add(info.Download);
        if (info.Download is null && info.Downloads.Count > 0) info.Download = info.Downloads[0];
        return info;
    }

    /// <summary>Fallback when release.878624.xyz is unreachable: reads GitHub Releases API (assets expose sha256 digest).</summary>
    private static async Task<UpdateInfo> CheckGitHubAsync(string ch, CancellationToken ct)
    {
        var url = ch == "beta"
            ? $"https://api.github.com/repos/{GitHubRepo}/releases?per_page=10"
            : $"https://api.github.com/repos/{GitHubRepo}/releases/latest";
        using var http = new HttpClient { Timeout = CheckTimeout };
        http.DefaultRequestHeaders.UserAgent.ParseAdd("EasyCase/" + CurrentVersion);
        http.DefaultRequestHeaders.Accept.ParseAdd("application/vnd.github+json");
        using var response = await http.GetAsync(url, ct);
        var text = await response.Content.ReadAsStringAsync(ct);
        if (!response.IsSuccessStatusCode)
            throw new InvalidOperationException($"GitHub Releases 返回 HTTP {(int)response.StatusCode}");
        using var doc = JsonDocument.Parse(text);
        JsonElement release;
        if (doc.RootElement.ValueKind == JsonValueKind.Array)
        {
            var found = false;
            release = default;
            foreach (var item in doc.RootElement.EnumerateArray())
            {
                if (item.ValueKind != JsonValueKind.Object) continue;
                if (item.TryGetProperty("draft", out var draft) && draft.ValueKind == JsonValueKind.True) continue;
                release = item;
                found = true;
                break;
            }
            if (!found) throw new InvalidOperationException("GitHub 暂无可用的发布版本");
        }
        else
        {
            if (doc.RootElement.ValueKind == JsonValueKind.Object && doc.RootElement.TryGetProperty("draft", out var isDraft) && isDraft.ValueKind == JsonValueKind.True)
                throw new InvalidOperationException("GitHub 暂无正式发布版本");
            release = doc.RootElement;
        }
        var tag = release.TryGetProperty("tag_name", out var t) ? t.GetString() ?? "" : "";
        var name = release.TryGetProperty("name", out var n) ? n.GetString() ?? "" : "";
        var version = tag.TrimStart('v', 'V');
        if (string.IsNullOrWhiteSpace(version))
        {
            var match = System.Text.RegularExpressions.Regex.Match(name, @"\d+\.\d+\.\d+");
            version = match.Success ? match.Value : "";
        }
        if (string.IsNullOrWhiteSpace(version)) throw new InvalidOperationException("GitHub 发布版本格式无法识别");
        long build = 0;
        var bodyText = release.TryGetProperty("body", out var bodyEl) ? bodyEl.GetString() ?? "" : "";
        var buildMatch = System.Text.RegularExpressions.Regex.Match(name + " " + bodyText, @"\((\d{11,})\)");
        if (buildMatch.Success) long.TryParse(buildMatch.Groups[1].Value, out build);
        // Compare with current build first; fall back to semantic version when build is absent.
        var updateAvailable = build > 0
            ? build > CurrentBuild
            : CompareSemver(version, CurrentVersion) > 0;
        var info = new UpdateInfo
        {
            UpdateAvailable = updateAvailable,
            Channel = ch,
            LatestVersion = version,
            LatestBuild = build,
            ForceUpdate = false,
            MinSupportedVersion = "0.1.0",
            ReleaseDate = release.TryGetProperty("published_at", out var pub) && pub.GetString() is { Length: >= 10 } published ? published[..10] : "",
            Notes = bodyText.Trim(),
        };
        var expectedAsset = $"easycase-{version}-windows-x64.zip";
        if (release.TryGetProperty("assets", out var assets) && assets.ValueKind == JsonValueKind.Array)
        {
            foreach (var asset in assets.EnumerateArray())
            {
                if (asset.ValueKind != JsonValueKind.Object) continue;
                var assetName = asset.TryGetProperty("name", out var an) ? an.GetString() ?? "" : "";
                if (!assetName.Equals(expectedAsset, StringComparison.OrdinalIgnoreCase)) continue;
                var digest = asset.TryGetProperty("digest", out var dg) ? dg.GetString() ?? "" : "";
                var sha256 = digest.StartsWith("sha256:", StringComparison.OrdinalIgnoreCase) ? digest[7..].Trim() : "";
                var dl = new UpdateDownload
                {
                    Url = asset.TryGetProperty("browser_download_url", out var bu) ? bu.GetString() ?? "" : "",
                    Sha256 = sha256,
                    Md5 = "",
                    Size = asset.TryGetProperty("size", out var sz) && sz.TryGetInt64(out var szv) ? szv : 0,
                    Label = "GitHub Releases",
                };
                if (!string.IsNullOrWhiteSpace(dl.Url))
                {
                    info.Download = dl;
                    info.Downloads.Add(dl);
                }
            }
        }
        if (info.Download is null)
        {
            // Release exists but no matching asset (e.g. still uploading): report as no update rather than crashing.
            info.UpdateAvailable = false;
        }
        return info;
    }

    private static int CompareSemver(string a, string b)
    {
        var pa = a.Split('.');
        var pb = b.Split('.');
        for (var i = 0; i < Math.Max(pa.Length, pb.Length); i++)
        {
            var va = i < pa.Length && int.TryParse(pa[i], out var x) ? x : 0;
            var vb = i < pb.Length && int.TryParse(pb[i], out var y) ? y : 0;
            if (va != vb) return va.CompareTo(vb);
        }
        return 0;
    }

    public static async Task<string> DownloadAsync(IReadOnlyList<UpdateDownload> downloads, string version,
        IProgress<(long Done, long Total)>? progress, CancellationToken ct = default)
    {
        Exception? last = null;
        foreach (var download in downloads)
        {
            try
            {
                return await DownloadOneAsync(download, version, progress, ct);
            }
            catch (Exception ex)
            {
                last = ex;
            }
        }
        throw last ?? new InvalidOperationException("没有可用的更新下载地址。");
    }

    private static async Task<string> DownloadOneAsync(UpdateDownload download, string version,
        IProgress<(long Done, long Total)>? progress, CancellationToken ct = default)
    {
        var folder = Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
            "EasyCase", "updates", SafeName(version));
        Directory.CreateDirectory(folder);
        var target = Path.Combine(folder, "package.zip");
        using var http = new HttpClient { Timeout = TimeSpan.FromMinutes(10) };
        using var response = await http.GetAsync(download.Url, HttpCompletionOption.ResponseHeadersRead, ct);
        if (!response.IsSuccessStatusCode)
            throw new InvalidOperationException($"下载失败：HTTP {(int)response.StatusCode}");
        var total = response.Content.Headers.ContentLength ?? download.Size;
        await using (var input = await response.Content.ReadAsStreamAsync(ct))
        await using (var output = File.Create(target))
        {
            var buffer = new byte[256 * 1024];
            long done = 0;
            while (true)
            {
                var read = await input.ReadAsync(buffer, ct);
                if (read <= 0) break;
                await output.WriteAsync(buffer.AsMemory(0, read), ct);
                done += read;
                progress?.Report((done, total));
            }
        }
        if (!string.IsNullOrWhiteSpace(download.Sha256))
        {
            var actual = await Sha256Async(target, ct);
            if (!actual.Equals(download.Sha256.Trim(), StringComparison.OrdinalIgnoreCase))
            {
                File.Delete(target);
                throw new InvalidOperationException("安装包校验失败（SHA-256 不一致），已删除下载文件。");
            }
        }
        return target;
    }

    public static string Extract(string package, string version)
    {
        var folder = Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
            "EasyCase", "updates", SafeName(version), "files");
        if (Directory.Exists(folder)) Directory.Delete(folder, true);
        Directory.CreateDirectory(folder);
        ZipFile.ExtractToDirectory(package, folder, true);
        // Packages are zipped from the publish folder root, but tolerate an extra single top-level folder.
        var exe = Path.Combine(folder, "EasyCase.exe");
        if (!File.Exists(exe))
        {
            var dirs = Directory.GetDirectories(folder);
            if (dirs.Length == 1 && File.Exists(Path.Combine(dirs[0], "EasyCase.exe"))) return dirs[0];
        }
        return folder;
    }

    /// <summary>Writes an updater script that waits for this process to exit, robocopies the new files and relaunches.</summary>
    public static void LaunchUpdater(string sourceDir, string version)
    {
        var targetDir = AppContext.BaseDirectory.TrimEnd('\\');
        var exe = Path.Combine(targetDir, "EasyCase.exe");
        var script = Path.Combine(Path.GetTempPath(), "easycase-update.ps1");
        var log = Path.Combine(Path.GetTempPath(), "easycase-update.log");
        var pid = Environment.ProcessId;
        File.WriteAllText(script, $"""
            $ErrorActionPreference = 'Continue'
            Start-Transcript -Path '{log.Replace("'", "''")}' -Force | Out-Null
            Wait-Process -Id {pid} -ErrorAction SilentlyContinue
            Start-Sleep -Milliseconds 900
            robocopy '{sourceDir.Replace("'", "''")}' '{targetDir.Replace("'", "''")}' /E /R:5 /W:1 /NFL /NDL
            Start-Sleep -Milliseconds 400
            Start-Process -FilePath '{exe.Replace("'", "''")}'
            Stop-Transcript | Out-Null
            Remove-Item -LiteralPath $MyInvocation.MyCommand.Path -Force -ErrorAction SilentlyContinue
            """);
        var psi = new ProcessStartInfo("powershell.exe")
        {
            UseShellExecute = false,
            CreateNoWindow = true,
            WindowStyle = ProcessWindowStyle.Hidden,
            Arguments = $"-NoProfile -ExecutionPolicy Bypass -File \"{script}\"",
        };
        Process.Start(psi);
    }

    private static string SafeName(string value)
    {
        var invalid = Path.GetInvalidFileNameChars();
        var cleaned = new string(value.Where(c => !invalid.Contains(c)).ToArray());
        return string.IsNullOrWhiteSpace(cleaned) ? "update" : cleaned;
    }

    private static async Task<string> Sha256Async(string path, CancellationToken ct)
    {
        await using var stream = File.OpenRead(path);
        var hash = await SHA256.HashDataAsync(stream, ct);
        return Convert.ToHexString(hash).ToLowerInvariant();
    }
}
