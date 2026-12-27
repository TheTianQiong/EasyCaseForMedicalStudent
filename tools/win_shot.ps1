param(
    [string]$ExePath = "",
    [string]$OutFile = "C:\tmp\easycase_shots\win_home.png",
    [int]$WaitSeconds = 5,
    [switch]$NoStart
)
Add-Type -AssemblyName System.Drawing
Add-Type -AssemblyName System.Windows.Forms
Add-Type @"
using System;
using System.Runtime.InteropServices;
public class WinShotNative {
    [DllImport("user32.dll")] public static extern bool SetProcessDPIAware();
    [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr hWnd);
    [DllImport("user32.dll")] public static extern bool ShowWindow(IntPtr hWnd, int nCmdShow);
    [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr hWnd, out RECT rect);
    [DllImport("user32.dll")] public static extern bool IsWindowVisible(IntPtr hWnd);
    [DllImport("user32.dll")] public static extern bool MoveWindow(IntPtr hWnd, int X, int Y, int nWidth, int nHeight, bool repaint);
    [DllImport("user32.dll")] public static extern bool SetWindowPos(IntPtr hWnd, IntPtr hWndInsertAfter, int X, int Y, int cx, int cy, uint uFlags);
    [DllImport("user32.dll")] public static extern bool PrintWindow(IntPtr hwnd, IntPtr hdcBlt, uint nFlags);
    public struct RECT { public int Left, Top, Right, Bottom; }
}
"@
[WinShotNative]::SetProcessDPIAware() | Out-Null
$p = Get-Process -Name "EasyCase" -ErrorAction SilentlyContinue | Select-Object -First 1
if (-not $p -and -not $NoStart) {
    if (-not $ExePath) { $ExePath = Join-Path $PSScriptRoot "..\windows\EasyCase\bin\x64\Release\net9.0-windows10.0.26100.0\EasyCase.exe" }
    $p = Start-Process -FilePath (Resolve-Path $ExePath) -PassThru
}
if (-not $p) { Write-Output "NO_PROCESS"; exit 2 }
$deadline = (Get-Date).AddSeconds($WaitSeconds + 12)
$h = [IntPtr]::Zero
while ((Get-Date) -lt $deadline) {
    Start-Sleep -Milliseconds 500
    $p.Refresh()
    if ($p.HasExited) { Write-Output "EXITED"; exit 3 }
    if ($p.MainWindowHandle -ne [IntPtr]::Zero -and [WinShotNative]::IsWindowVisible($p.MainWindowHandle)) { $h = $p.MainWindowHandle; break }
}
if ($h -eq [IntPtr]::Zero) { Write-Output "NO_WINDOW"; exit 4 }
Start-Sleep -Seconds $WaitSeconds
$screen = [System.Windows.Forms.Screen]::PrimaryScreen.Bounds
Write-Output ("SCREEN " + $screen.Width + "x" + $screen.Height)
[WinShotNative]::ShowWindow($h, 9) | Out-Null
$r = New-Object WinShotNative+RECT
[WinShotNative]::GetWindowRect($h, [ref]$r) | Out-Null
$w = $r.Right - $r.Left; $hh = $r.Bottom - $r.Top
if ($hh -gt ($screen.Height - 90)) { $hh = $screen.Height - 90 }
$sx = [Math]::Max(8, [Math]::Min($r.Left, $screen.Width - $w - 8))
$sy = [Math]::Max(8, [Math]::Min($r.Top, $screen.Height - $hh - 70))
# Put our own window on top so the crop only shows our app (works even if foreground lock rejects SetForegroundWindow).
[WinShotNative]::SetWindowPos($h, [IntPtr](-1), $sx, $sy, $w, $hh, 0x0040) | Out-Null
[WinShotNative]::SetForegroundWindow($h) | Out-Null
Start-Sleep -Milliseconds 1200
[WinShotNative]::GetWindowRect($h, [ref]$r) | Out-Null
$w = $r.Right - $r.Left; $hh = $r.Bottom - $r.Top
Write-Output ("RECT " + $r.Left + "," + $r.Top + " " + $w + "x" + $hh)
$bmp = New-Object System.Drawing.Bitmap($w, $hh)
$g = [System.Drawing.Graphics]::FromImage($bmp)
$g.CopyFromScreen($r.Left, $r.Top, 0, 0, (New-Object System.Drawing.Size($w, $hh)))
[WinShotNative]::SetWindowPos($h, [IntPtr](-2), 0, 0, 0, 0, 0x0013) | Out-Null
$dir = Split-Path $OutFile -Parent
if (-not (Test-Path $dir)) { New-Item -ItemType Directory -Path $dir -Force | Out-Null }
$bmp.Save($OutFile, [System.Drawing.Imaging.ImageFormat]::Png)
$g.Dispose(); $bmp.Dispose()
Write-Output ("SAVED " + $OutFile)
