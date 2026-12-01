param([switch]$PublishOnly)

$ErrorActionPreference = 'Stop'
$publishPath = Join-Path $PSScriptRoot 'build/publish/yariu-win-x64'
Push-Location $PSScriptRoot
try {
    dotnet publish Yariu.Windows.csproj --configuration Release --runtime win-x64 --self-contained true --output $publishPath
    if ($LASTEXITCODE -ne 0) { throw "dotnet publish failed ($LASTEXITCODE)" }
    if (-not $PublishOnly) {
        & "$PSScriptRoot/install-local.ps1" -PublishPath $publishPath
    }
}
finally {
    Pop-Location
}
