<#
.SYNOPSIS
    Build, self-test and prepare the LingoFuse-kotlinAgent probe.

.DESCRIPTION
    Requires JDK 22 or later and Kotlin 2.x (kotlinc). The vendored LingoFuse
    Kotlin binding uses the JDK Foreign Function & Memory API and has no
    third-party dependencies. The script compiles main and test sources with
    kotlinc, copies kotlin-stdlib.jar next to the build output, and runs the
    plain-Kotlin protocol self-test.
#>

[CmdletBinding()]
param(
    [string]$Kotlinc = '',
    [switch]$Clean
)

$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
$buildDir = Join-Path $root 'build'
$mainOut = Join-Path $buildDir 'classes'
$testOut = Join-Path $buildDir 'test-classes'
$libDir = Join-Path $buildDir 'libs'

function Remove-Tree([string]$path) {
    if (-not (Test-Path -LiteralPath $path)) { return }
    try {
        [System.IO.Directory]::Delete($path, $true)
    } catch {
        Remove-Item -LiteralPath $path -Recurse -Force -ErrorAction Stop
    }
}

function Resolve-Kotlinc([string]$explicit) {
    if (-not [string]::IsNullOrWhiteSpace($explicit)) {
        if (-not (Test-Path -LiteralPath $explicit)) { throw "kotlinc not found at $explicit" }
        return (Resolve-Path -LiteralPath $explicit).Path
    }
    if (-not [string]::IsNullOrWhiteSpace($env:KOTLIN_HOME)) {
        $candidate = Join-Path $env:KOTLIN_HOME 'bin\kotlinc.bat'
        if (Test-Path -LiteralPath $candidate) { return $candidate }
        $candidate = Join-Path $env:KOTLIN_HOME 'bin\kotlinc'
        if (Test-Path -LiteralPath $candidate) { return $candidate }
    }
    $cmd = Get-Command kotlinc.bat -ErrorAction SilentlyContinue
    if ($null -eq $cmd) { $cmd = Get-Command kotlinc -ErrorAction SilentlyContinue }
    if ($null -eq $cmd) {
        throw 'kotlinc not found: pass -Kotlinc, set KOTLIN_HOME, or add the Kotlin bin directory to PATH'
    }
    return $cmd.Source
}

$kotlincPath = Resolve-Kotlinc $Kotlinc
$kotlinHome = Split-Path -Parent (Split-Path -Parent $kotlincPath)
$stdlib = Join-Path $kotlinHome 'lib\kotlin-stdlib.jar'
if (-not (Test-Path -LiteralPath $stdlib)) {
    throw "kotlin-stdlib.jar missing next to $kotlincPath"
}
$java = (Get-Command java -ErrorAction Stop).Source

if ($Clean) {
    Remove-Tree $buildDir
    Start-Sleep -Milliseconds 300
}
New-Item -ItemType Directory -Force -Path $mainOut, $testOut, $libDir | Out-Null
Copy-Item -LiteralPath $stdlib -Destination (Join-Path $libDir 'kotlin-stdlib.jar') -Force

$mainSources = @(Get-ChildItem -LiteralPath (Join-Path $root 'src\main\kotlin') -Recurse -Filter '*.kt' |
    Sort-Object FullName | ForEach-Object { $_.FullName })
if ($mainSources.Count -eq 0) { throw 'No Kotlin main sources found.' }

& $kotlincPath '-d' $mainOut '-jvm-target' '21' @mainSources
if ($LASTEXITCODE -ne 0) { throw "kotlinc main compile failed with exit code $LASTEXITCODE" }

$testSources = @(Get-ChildItem -LiteralPath (Join-Path $root 'src\test\kotlin') -Recurse -Filter '*.kt' |
    Sort-Object FullName | ForEach-Object { $_.FullName })
if ($testSources.Count -eq 0) { throw 'No Kotlin test sources found.' }

& $kotlincPath '-classpath' $mainOut "-Xfriend-paths=$mainOut" '-d' $testOut '-jvm-target' '21' @testSources
if ($LASTEXITCODE -ne 0) { throw "kotlinc test compile failed with exit code $LASTEXITCODE" }

& $java '--enable-native-access=ALL-UNNAMED' '-cp' "$testOut;$mainOut;$libDir\kotlin-stdlib.jar" 'z_agenthub.ProtocolSelfTest'
if ($LASTEXITCODE -ne 0) { throw "ProtocolSelfTest failed with exit code $LASTEXITCODE" }

$info = @(
    "built_at=$((Get-Date).ToString('yyyy-MM-dd HH:mm:ss'))",
    "main_sources=$($mainSources.Count)",
    "test_sources=$($testSources.Count)"
)
Set-Content -LiteralPath (Join-Path $buildDir 'build-info.txt') -Value $info -Encoding utf8

Write-Host ''
Write-Host 'Build complete.'
Write-Host 'Run the probe (ensure the LingoFuse native library is on PATH):'
Write-Host 'java --enable-native-access=ALL-UNNAMED -cp "build/classes;build/libs/kotlin-stdlib.jar" z_agenthub.ZAgentHubProbe'