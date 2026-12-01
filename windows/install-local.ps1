param([Parameter(Mandatory = $true)][string]$PublishPath)

$ErrorActionPreference = 'Stop'
$profilePath = [Environment]::GetFolderPath('UserProfile')
$desktopPath = [Environment]::GetFolderPath('DesktopDirectory')
$installPath = Join-Path $profilePath 'Yariu'
$exePath = Join-Path $installPath 'Yariu.exe'
$shortcutPath = Join-Path $desktopPath 'Yariu.lnk'

if (-not (Test-Path -LiteralPath (Join-Path $PublishPath 'Yariu.exe') -PathType Leaf)) {
    throw "Yariu.exe not found in '$PublishPath'."
}
if (Get-Process -Name Yariu -ErrorAction SilentlyContinue | Where-Object Path -EQ $exePath) {
    throw "Exit Yariu from its tray menu before updating '$installPath'."
}

$stagingPath = Join-Path $profilePath "Yariu-build-$([Guid]::NewGuid())"
$newPath = Join-Path $stagingPath 'app'
$previousPath = Join-Path $stagingPath 'previous'
[IO.Directory]::CreateDirectory($stagingPath) | Out-Null
try {
    Copy-Item -LiteralPath $PublishPath -Destination $newPath -Recurse
    if ([IO.Directory]::Exists($installPath)) {
        [IO.Directory]::Move($installPath, $previousPath)
    }
    try {
        [IO.Directory]::Move($newPath, $installPath)
    }
    catch {
        if ([IO.Directory]::Exists($previousPath)) {
            [IO.Directory]::Move($previousPath, $installPath)
        }
        throw
    }
    if ([IO.Directory]::Exists($previousPath)) {
        Remove-Item -LiteralPath $previousPath -Recurse -Force
    }
}
finally {
    if (-not [IO.Directory]::Exists($previousPath)) {
        Remove-Item -LiteralPath $stagingPath -Recurse -Force
    }
}

$shell = New-Object -ComObject WScript.Shell
$shortcut = $shell.CreateShortcut($shortcutPath)
$shortcut.TargetPath = $exePath
$shortcut.WorkingDirectory = $installPath
$shortcut.IconLocation = "$exePath,0"
$shortcut.Save()

Write-Output "Installed: $exePath"
Write-Output "Desktop shortcut: $shortcutPath"
