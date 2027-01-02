# Moves the installed app around with the mouse, like a person would, and fails if the window ends up
# somewhere else. Needs a screen, as in the Desktop workflow. try-window.ps1 <Stoatmeal.exe> <picture folder>
param([string]$Exe, [string]$Pictures)

Add-Type -AssemblyName System.Windows.Forms, System.Drawing
Add-Type -Namespace Win -Name Api -MemberDefinition @'
[StructLayout(LayoutKind.Sequential)] public struct Rect { public int Left, Top, Right, Bottom; }
[DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr window, out Rect rect);
[DllImport("user32.dll")] public static extern bool IsZoomed(IntPtr window);
[DllImport("user32.dll")] public static extern bool IsIconic(IntPtr window);
[DllImport("user32.dll")] public static extern bool IsWindowVisible(IntPtr window);
[DllImport("user32.dll")] public static extern bool ShowWindow(IntPtr window, int command);
[DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr window);
[DllImport("user32.dll")] public static extern IntPtr GetForegroundWindow();
[DllImport("user32.dll")] public static extern IntPtr WindowFromPoint(long point);
[DllImport("user32.dll")] public static extern bool SetCursorPos(int x, int y);
[DllImport("user32.dll")] public static extern void mouse_event(uint flags, int x, int y, uint data, UIntPtr extra);
[DllImport("user32.dll")] public static extern bool SetProcessDPIAware();
'@
[Win.Api]::SetProcessDPIAware() | Out-Null
New-Item -ItemType Directory -Force $Pictures | Out-Null
$screen = [System.Windows.Forms.Screen]::PrimaryScreen
$area = $screen.WorkingArea
$script:failed = $false

function Rect { $r = New-Object Win.Api+Rect; [Win.Api]::GetWindowRect($window, [ref]$r) | Out-Null; $r }
function Picture($name) {
    $picture = New-Object System.Drawing.Bitmap $screen.Bounds.Width, $screen.Bounds.Height
    [System.Drawing.Graphics]::FromImage($picture).CopyFromScreen(0, 0, 0, 0, $picture.Size)
    $picture.Save("$Pictures/$name.png")
}
function Button($flags) { [Win.Api]::mouse_event($flags, 0, 0, 0, [UIntPtr]::Zero) }
function MoveMouse($x, $y) {
    [Win.Api]::SetCursorPos($x, $y) | Out-Null
    Button 1 # so that the system sees a mouse that moved
    Start-Sleep -Milliseconds 25
}
function Click($x, $y, $times = 1) {
    MoveMouse $x $y; Start-Sleep -Milliseconds 300
    for ($i = 0; $i -lt $times; $i++) { Button 2; Start-Sleep -Milliseconds 40; Button 4; Start-Sleep -Milliseconds 60 }
    Start-Sleep -Milliseconds 1500
}
function Drag($toX, $toY) {
    $r = Rect
    $x = [Math]::Max($r.Left, 0) + 200; $y = [Math]::Max($r.Top, 0) + 18
    MoveMouse $x $y; Start-Sleep -Milliseconds 300; Button 2; Start-Sleep -Milliseconds 100
    for ($i = 1; $i -le 30; $i++) { MoveMouse ([int]($x + ($toX - $x) * $i / 30)) ([int]($y + ($toY - $y) * $i / 30)) }
    Start-Sleep -Milliseconds 700; Button 4; Start-Sleep -Milliseconds 1500
}
function Check($what, [scriptblock]$ok) {
    $r = Rect
    $width = $r.Right - $r.Left; $height = $r.Bottom - $r.Top; $maximised = [Win.Api]::IsZoomed($window)
    $good = & $ok
    if (-not $good) { $script:failed = $true }
    Write-Output "$(if ($good) { 'ok  ' } else { 'FAIL' }) ${what}: $($r.Left),$($r.Top) ${width}x$height maximised=$maximised"
}
function Near($a, $b) { [Math]::Abs($a - $b) -le 20 }

$app = Start-Process $Exe -PassThru
Start-Sleep 25
Picture "windows-app"
if ($app.HasExited) { Write-Output "::error::Stoatmeal closed by itself"; exit 1 }
$window = (Get-Process Stoatmeal | Where-Object MainWindowHandle -ne 0 | Select-Object -First 1).MainWindowHandle
[Win.Api]::SetForegroundWindow($window) | Out-Null
Write-Output "Room on the screen: $($area.Width)x$($area.Height)"

Check "starts within the screen" { $width -le $area.Width + 20 -and $height -le $area.Height + 20 }
# The first time the mouse gets there takes longest, as the app has only just started
MoveMouse 300 200; Start-Sleep 1; MoveMouse 200 18; Start-Sleep 1
Write-Output "Window $window, in front: $([Win.Api]::GetForegroundWindow()), under the mouse: $([Win.Api]::WindowFromPoint((18L -shl 32) + 200))"
Drag 0 ($area.Height / 2)
$r = Rect
Write-Output "First drag to the left: $($r.Left),$($r.Top) $($r.Right - $r.Left) wide, in front: $([Win.Api]::GetForegroundWindow())"
if (-not (Near ($r.Right - $r.Left) ($area.Width / 2))) { Drag 0 ($area.Height / 2) }
Check "left side" { (Near $r.Left 0) -and (Near $width ($area.Width / 2)) -and (Near $height $area.Height) }
Picture "windows-left"
# Snapping can offer other windows for the free half, which goes away with Escape
[System.Windows.Forms.SendKeys]::SendWait("{ESC}"); Start-Sleep 1
Drag 500 200
Check "pulled off the side" { -not $maximised -and $width -gt $area.Width * 0.7 }
# The same while another program is in front
$other = Start-Process notepad -PassThru; Start-Sleep 4
Write-Output "Window $window, in front: $([Win.Api]::GetForegroundWindow())"
Picture "windows-behind"
Stop-Process $other -ErrorAction SilentlyContinue; Get-Process notepad -ErrorAction SilentlyContinue | Stop-Process; Start-Sleep 1
Drag 500 0
Check "top" { $maximised }
Picture "windows-top"
Drag 500 250
Check "pulled out of maximised" { -not $maximised -and $r.Top -gt 150 }
$r = Rect
Click ($r.Left + 200) ($r.Top + 18) 2
Check "double click" { $maximised }
Click 200 14 2
Check "double click again" { -not $maximised }
# To the left edge, or the buttons are off the screen
Drag 200 60
$r = Rect
Click ($r.Right - 74) ($r.Top + 18)
if (-not [Win.Api]::IsZoomed($window)) { Picture "windows-button" }
Check "maximise button" { $maximised }
Click ($area.Width - 66) 14
Check "restore button" { -not $maximised }
$r = Rect
Click ($r.Right - 118) ($r.Top + 18)
Check "minimise button" { [Win.Api]::IsIconic($window) }
[Win.Api]::ShowWindow($window, 9) | Out-Null; Start-Sleep 2
Picture "windows-end"
$r = Rect
Click ($r.Right - 30) ($r.Top + 18)
Start-Sleep 3
# It keeps running beside the clock, and opens again from there or by starting it a second time
Check "close button" { -not [Win.Api]::IsWindowVisible($window) -and -not $app.HasExited }
Start-Process $Exe
Start-Sleep 8
$window = (Get-Process Stoatmeal | Where-Object MainWindowHandle -ne 0 | Select-Object -First 1).MainWindowHandle
Check "opens again" { $window -and [Win.Api]::IsWindowVisible($window) -and -not $app.HasExited }
Picture "windows-again"
Get-Process Stoatmeal | Stop-Process
if ($script:failed) { Write-Output "::error::The window doesn't behave"; exit 1 }
