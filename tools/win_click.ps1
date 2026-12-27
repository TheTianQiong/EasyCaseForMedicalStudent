param(
    [int]$X = 0,
    [int]$Y = 0,
    [string]$Keys = "",
    [string]$Paste = "",
    [switch]$CtrlA,
    [switch]$Enter,
    [switch]$NoClick,
    [int]$Wheel = 0,
    [int]$AfterMs = 900
)
Add-Type -AssemblyName System.Windows.Forms
Add-Type @"
using System;
using System.Runtime.InteropServices;
public class WinActNative {
    [DllImport("user32.dll")] public static extern bool SetProcessDPIAware();
    [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr hWnd);
    [DllImport("user32.dll")] public static extern bool ShowWindow(IntPtr hWnd, int nCmdShow);
    [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr hWnd, out RECT rect);
    [DllImport("user32.dll")] public static extern bool SetWindowPos(IntPtr hWnd, IntPtr after, int X, int Y, int cx, int cy, uint flags);
    [DllImport("user32.dll")] public static extern bool SetCursorPos(int X, int Y);
    [DllImport("user32.dll")] public static extern void mouse_event(uint flags, uint dx, uint dy, uint data, UIntPtr extra);
    public struct RECT { public int Left, Top, Right, Bottom; }
    public static void Wheel(int delta) { mouse_event(0x0800, 0, 0, unchecked((uint)delta), UIntPtr.Zero); }
}
"@
[WinActNative]::SetProcessDPIAware() | Out-Null
$p = Get-Process -Name "EasyCase" -ErrorAction SilentlyContinue | Select-Object -First 1
if (-not $p) { Write-Output "NO_PROCESS"; exit 2 }
$h = $p.MainWindowHandle
if ($h -eq [IntPtr]::Zero) { Write-Output "NO_WINDOW"; exit 3 }
$r = New-Object WinActNative+RECT
[WinActNative]::GetWindowRect($h, [ref]$r) | Out-Null
$w = $r.Right - $r.Left; $hh = $r.Bottom - $r.Top
$screen = [System.Windows.Forms.Screen]::PrimaryScreen.Bounds
if ($hh -gt ($screen.Height - 90)) { $hh = $screen.Height - 90 }
$sx = [Math]::Max(8, [Math]::Min($r.Left, $screen.Width - $w - 8))
$sy = [Math]::Max(8, [Math]::Min($r.Top, $screen.Height - $hh - 70))
[WinActNative]::SetWindowPos($h, [IntPtr](-1), $sx, $sy, $w, $hh, 0x0040) | Out-Null
[WinActNative]::SetForegroundWindow($h) | Out-Null
Start-Sleep -Milliseconds 500
[WinActNative]::GetWindowRect($h, [ref]$r) | Out-Null
Write-Output ("RECT " + $r.Left + "," + $r.Top + " " + ($r.Right - $r.Left) + "x" + ($r.Bottom - $r.Top))
if (-not $NoClick) {
    [WinActNative]::SetCursorPos($r.Left + $X, $r.Top + $Y) | Out-Null
    Start-Sleep -Milliseconds 120
    [WinActNative]::mouse_event(2, 0, 0, 0, [UIntPtr]::Zero)
    Start-Sleep -Milliseconds 60
    [WinActNative]::mouse_event(4, 0, 0, 0, [UIntPtr]::Zero)
    Start-Sleep -Milliseconds 450
}
$ws = New-Object -ComObject WScript.Shell
if ($Paste) {
    Set-Clipboard -Value $Paste
    Start-Sleep -Milliseconds 150
    $ws = New-Object -ComObject WScript.Shell
    if ($CtrlA) { $ws.SendKeys("^a"); Start-Sleep -Milliseconds 80 }
    $ws.SendKeys("^v")
    Start-Sleep -Milliseconds 250
}
if ($Keys) {
    $ws = New-Object -ComObject WScript.Shell
    if ($CtrlA) { $ws.SendKeys("^a"); Start-Sleep -Milliseconds 80 }
    $ws.SendKeys($Keys)
    Start-Sleep -Milliseconds 250
}
if ($Enter) { $ws = New-Object -ComObject WScript.Shell; $ws.SendKeys("{ENTER}"); Start-Sleep -Milliseconds 250 }
if ($Wheel -ne 0) { [WinActNative]::Wheel($Wheel); Start-Sleep -Milliseconds 500 }
Start-Sleep -Milliseconds $AfterMs
[WinActNative]::SetWindowPos($h, [IntPtr](-2), 0, 0, 0, 0, 0x0013) | Out-Null
Write-Output "DONE"
