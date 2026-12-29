<#
.SYNOPSIS
    Compila plugins de BlockTics y los despliega en <Workspace>\deploy\extensions\.

.EXAMPLE
    .\scripts\deploy-plugins.ps1 -Workspace "C:\proyectos\mi-proyecto" -Plugins @("apps:app-mi-app") -Restart
#>
param(
    [Parameter(Mandatory = $true)]
    [string]$Workspace,

    [Parameter(Mandatory = $true)]
    [string[]]$Plugins,

    [switch]$SkipBuild,
    [switch]$Restart
)

$ErrorActionPreference = "Stop"
$RepoRoot = Split-Path -Parent $PSScriptRoot
$ExtDir = Join-Path $Workspace "deploy\extensions"

if (-not (Test-Path $Workspace)) {
    throw "No existe el workspace: $Workspace"
}
New-Item -ItemType Directory -Force -Path $ExtDir | Out-Null

if (-not $SkipBuild) {
    [string[]]$tasks = @($Plugins | ForEach-Object { ":$_`:jar" })
    Write-Host "Compilando en BlockTics: $($tasks -join ' ')" -ForegroundColor Cyan
    Push-Location $RepoRoot
    try {
        & .\gradlew.bat @tasks --no-daemon
        if ($LASTEXITCODE -ne 0) { throw "Falló la compilación Gradle." }
    } finally {
        Pop-Location
    }
}

foreach ($plugin in $Plugins) {
    $relPath = $plugin.Replace(":", "\")
    $libsDir = Join-Path $RepoRoot "$relPath\build\libs"
    $jars = Get-ChildItem $libsDir -Filter "*.jar" -ErrorAction Stop | Where-Object { $_.Name -notmatch "-plain\.jar$" }
    foreach ($jar in $jars) {
        Copy-Item $jar.FullName $ExtDir -Force
        Write-Host "Desplegado -> $ExtDir\$($jar.Name) ($($jar.Length) bytes)" -ForegroundColor Green
    }
}

if ($Restart) {
    $composeFile = Join-Path $Workspace "docker\docker-compose.yml"
    $envFile = Join-Path $Workspace "docker\.env"
    if (-not (Test-Path $composeFile)) {
        throw "No se encontró $composeFile"
    }
    Write-Host "Reiniciando servicio app en $Workspace..." -ForegroundColor Cyan
    if (Test-Path $envFile) {
        docker compose -f $composeFile --env-file $envFile restart app
    } else {
        docker compose -f $composeFile restart app
    }
}
