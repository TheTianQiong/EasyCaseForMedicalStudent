using System.Diagnostics;
using System.Globalization;
using System.Runtime.InteropServices;

namespace EasyCase.Core;

/// <summary>
/// Local standard logger for troubleshooting. Writes timestamped, desensitized lines to
/// %LOCALAPPDATA%\EasyCase\logs\easycase-YYYYMMDD.log, rotates by size and keeps the newest files.
/// </summary>
public static class AppLog
{
    private const long MaxFileBytes = 2L * 1024 * 1024;
    private const int MaxFiles = 7;
    private const int MaxReadChars = 300_000;
    private const int MaxErrorChars = 6000;

    private static readonly object Gate = new();
    private static readonly object WriteGate = new();
    private static bool _initialized;

    [DllImport("user32.dll")]
    private static extern int GetSystemMetrics(int nIndex);

    public static string LogDir => Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "EasyCase", "logs");

    public static void Init()
    {
        if (_initialized) return;
        lock (Gate)
        {
            if (_initialized) return;
            _initialized = true;
            try
            {
                Directory.CreateDirectory(LogDir);
                AppDomain.CurrentDomain.UnhandledException += (_, e) =>
                {
                    var ex = e.ExceptionObject as Exception;
                    Error("Crash", $"unhandled terminating={e.IsTerminating} type={e.ExceptionObject?.GetType().Name} msg={ex?.Message}", ex);
                };
                TaskScheduler.UnobservedTaskException += (_, e) =>
                {
                    Error("Crash", "unobserved task exception", e.Exception);
                };
            }
            catch
            {
                // logging must never crash the app
            }
        }
        Info("App", "===== EasyCase 启动 =====");
        Info("App", $"device {DeviceInfo()}");
        Info("App", $"app version={UpdateService.DisplayVersion} exe={Path.GetFileName(Environment.ProcessPath ?? "EasyCase.exe")}");
    }

    public static void Debug(string tag, string message) => Write("DEBUG", tag, message, null, 2000);
    public static void Info(string tag, string message) => Write("INFO", tag, message, null, 2000);
    public static void Warn(string tag, string message, Exception? ex = null) => Write("WARN", tag, message, ex, MaxErrorChars);
    public static void Error(string tag, string message, Exception? ex = null) => Write("ERROR", tag, message, ex, MaxErrorChars);

    public static void Action(string action, string detail = "")
    {
        var msg = string.IsNullOrWhiteSpace(detail) ? $"action={action}" : $"action={action} {detail}";
        Write("INFO", "UserAction", msg, null, 2000);
    }

    private static void Write(string level, string tag, string message, Exception? ex, int maxChars)
    {
        try
        {
            var text = message;
            if (ex is not null)
                text = $"{text} | {ex.GetType().FullName}: {ex.Message} | {ex}";
            var safe = LogRedactor.Sanitize(text, maxChars);
            var now = DateTimeOffset.Now;
            var stamp = now.ToString("yyyy-MM-dd HH:mm:ss.fff zzz", CultureInfo.InvariantCulture);
            var day = now.ToString("yyyyMMdd", CultureInfo.InvariantCulture);
            var thread = Environment.CurrentManagedThreadId;
            var line = $"{stamp} [{level}] [tid:{thread}] [{tag}] {safe}";
            lock (WriteGate)
            {
                try
                {
                    Directory.CreateDirectory(LogDir);
                    var file = Path.Combine(LogDir, $"easycase-{day}.log");
                    if (File.Exists(file) && new FileInfo(file).Length >= MaxFileBytes)
                    {
                        var rotated = Path.Combine(LogDir, $"easycase-{day}-{DateTime.Now.Ticks}.log");
                        try { File.Move(file, rotated); } catch { }
                        file = Path.Combine(LogDir, $"easycase-{day}.log");
                    }
                    File.AppendAllText(file, line + Environment.NewLine);
                    Cleanup();
                }
                catch
                {
                    // logging must never crash the app
                }
            }
            System.Diagnostics.Debug.WriteLine($"EasyCase/{tag}: {safe}");
        }
        catch
        {
            // logging must never crash the app
        }
    }

    private static void Cleanup()
    {
        try
        {
            var files = Directory.EnumerateFiles(LogDir, "easycase-*.log")
                .Select(p => new FileInfo(p))
                .OrderByDescending(f => f.LastWriteTimeUtc)
                .ToList();
            foreach (var old in files.Skip(MaxFiles))
            {
                try { old.Delete(); } catch { }
            }
        }
        catch
        {
            // ignore
        }
    }

    public static string ReadRecent(int maxChars = MaxReadChars)
    {
        try
        {
            if (!Directory.Exists(LogDir)) return "";
            var files = Directory.EnumerateFiles(LogDir, "easycase-*.log")
                .Select(p => new FileInfo(p))
                .OrderBy(f => f.LastWriteTimeUtc)
                .ToList();
            var sb = new System.Text.StringBuilder();
            foreach (var f in files)
            {
                try { sb.Append(File.ReadAllText(f.FullName)); } catch { }
            }
            var text = sb.ToString();
            return text.Length > maxChars
                ? $"…(仅显示最近 {maxChars / 1024} KB 日志){Environment.NewLine}" + text[^maxChars..]
                : text;
        }
        catch
        {
            return "";
        }
    }

    public static string ExportText()
    {
        var header = "# EasyCase Windows 运行日志" + Environment.NewLine +
                     $"# 导出时间：{DateTimeOffset.Now:yyyy-MM-dd HH:mm:ss zzz}" + Environment.NewLine +
                     $"# 设备：{DeviceInfo()}" + Environment.NewLine + Environment.NewLine;
        return header + ReadRecent();
    }

    public static void Clear()
    {
        try
        {
            if (Directory.Exists(LogDir))
            {
                foreach (var file in Directory.EnumerateFiles(LogDir, "easycase-*.log"))
                {
                    try { File.Delete(file); } catch { }
                }
            }
        }
        catch
        {
            // ignore
        }
        Info("AppLog", "日志已清空");
    }

    public static string DeviceInfo()
    {
        try
        {
            var w = 0;
            var h = 0;
            try
            {
                w = GetSystemMetrics(0);
                h = GetSystemMetrics(1);
            }
            catch
            {
                // ignore screen metrics
            }
            long workingMb = 0;
            try
            {
                using var p = Process.GetCurrentProcess();
                workingMb = p.WorkingSet64 / 1024 / 1024;
            }
            catch
            {
                // ignore
            }
            return $"os={RuntimeInformation.OSDescription}, osArch={RuntimeInformation.OSArchitecture}, " +
                   $"processArch={RuntimeInformation.ProcessArchitecture}, framework={RuntimeInformation.FrameworkDescription}, " +
                   $"cpuCores={Environment.ProcessorCount}, culture={CultureInfo.CurrentUICulture.Name}, " +
                   $"timezone={TimeZoneInfo.Local.Id}, screen={w}x{h}, workingSetMb={workingMb}, " +
                   $"systemPageMb={(long)GC.GetGCMemoryInfo().TotalAvailableMemoryBytes / 1024 / 1024}";
        }
        catch (Exception e)
        {
            return $"unknown ({e.GetType().Name}: {e.Message})";
        }
    }
}
