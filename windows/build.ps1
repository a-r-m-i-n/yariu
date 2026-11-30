# Publish a self-contained Windows app. The output folder can be zipped and copied to another PC.
$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    dotnet publish Yariu.Windows.csproj --configuration Release --runtime win-x64 --self-contained true --output build/publish/yariu-win-x64
    if ($LASTEXITCODE -ne 0) { throw "dotnet publish failed ($LASTEXITCODE)" }
}
finally {
    Pop-Location
}
