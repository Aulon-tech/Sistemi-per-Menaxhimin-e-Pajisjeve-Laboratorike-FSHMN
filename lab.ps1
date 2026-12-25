<#
  Skript ndërtimi dhe nisjeje (pa Maven).

  Përdorimi:
    .\lab.ps1 build                 # shkarkon varësitë (njëherë) dhe kompilon
    .\lab.ps1 test                  # kompilon dhe ekzekuton të gjitha testet JUnit
    .\lab.ps1 server [--port 1099]  # nis serverin (Java RMI); --mem = databazë e përkohshme
    .\lab.ps1 client [host] [port]  # nis klientin e konsolës
    .\lab.ps1 gui    [host] [port]  # nis klientin GRAFIK (Swing)
    .\lab.ps1 demo   [host] [port]  # demonstrimi: 5 përdorues, 2 mikroskopë, i njëjti interval

  Me Maven (alternativë): mvn test  /  mvn package  →  java -jar target/lab-system.jar
#>
param(
    [Parameter(Position = 0)]
    [ValidateSet('build', 'test', 'server', 'client', 'gui', 'demo')]
    [string]$Command = 'build',
    [Parameter(ValueFromRemainingArguments = $true)]
    [string[]]$Rest = @()
)
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
[Console]::InputEncoding = [System.Text.Encoding]::UTF8

$Root = $PSScriptRoot
$Lib = Join-Path $Root 'lib'
$Out = Join-Path $Root 'out'
$MainOut = Join-Path $Out 'main'
$TestOut = Join-Path $Out 'test'
$H2 = Join-Path $Lib 'h2-2.2.224.jar'
$JUnit = Join-Path $Lib 'junit-platform-console-standalone-1.10.2.jar'
$Deps = [ordered]@{
    $H2    = 'https://repo1.maven.org/maven2/com/h2database/h2/2.2.224/h2-2.2.224.jar'
    $JUnit = 'https://repo1.maven.org/maven2/org/junit/platform/junit-platform-console-standalone/1.10.2/junit-platform-console-standalone-1.10.2.jar'
}
$JavaOpts = @('-Dstdout.encoding=UTF-8', '-Dstderr.encoding=UTF-8', '-Dfile.encoding=UTF-8')

function Get-Dependencies {
    New-Item -ItemType Directory -Force $Lib | Out-Null
    foreach ($path in $Deps.Keys) {
        if (-not (Test-Path $path)) {
            Write-Host "Po shkarkohet $(Split-Path $path -Leaf) nga Maven Central ..."
            Invoke-WebRequest -Uri $Deps[$path] -OutFile $path -UseBasicParsing
        }
    }
}

function Invoke-Build {
    Get-Dependencies
    if (Test-Path $Out) { Remove-Item -Recurse -Force $Out }
    New-Item -ItemType Directory -Force $MainOut, $TestOut | Out-Null

    $mainSrc = Get-ChildItem -Recurse -Filter *.java (Join-Path $Root 'src\main\java') | ForEach-Object { $_.FullName }
    & javac -encoding UTF-8 --release 17 -d $MainOut $mainSrc
    if ($LASTEXITCODE -ne 0) { throw 'Kompilimi i kodit kryesor dështoi' }
    Copy-Item (Join-Path $Root 'src\main\resources\*') $MainOut -Recurse

    $testSrc = Get-ChildItem -Recurse -Filter *.java (Join-Path $Root 'src\test\java') | ForEach-Object { $_.FullName }
    & javac -encoding UTF-8 --release 17 -cp "$MainOut;$JUnit" -d $TestOut $testSrc
    if ($LASTEXITCODE -ne 0) { throw 'Kompilimi i testeve dështoi' }
    Write-Host 'Ndërtimi përfundoi me sukses.' -ForegroundColor Green
}

switch ($Command) {
    'build' { Invoke-Build }
    'test' {
        Invoke-Build
        & java @JavaOpts -jar $JUnit execute --class-path "$MainOut;$TestOut;$H2" --scan-class-path $TestOut --details=tree
        exit $LASTEXITCODE
    }
    'server' {
        if (-not (Test-Path $MainOut)) { Invoke-Build }
        & java @JavaOpts -cp "$MainOut;$H2" fshmn.lab.server.LabServer @Rest
    }
    'client' {
        if (-not (Test-Path $MainOut)) { Invoke-Build }
        & java @JavaOpts -cp "$MainOut" fshmn.lab.client.ConsoleClient @Rest
    }
    'gui' {
        if (-not (Test-Path $MainOut)) { Invoke-Build }
        & javaw @JavaOpts -cp "$MainOut" fshmn.lab.client.gui.LabGuiClient @Rest
    }
    'demo' {
        if (-not (Test-Path $MainOut)) { Invoke-Build }
        & java @JavaOpts -cp "$MainOut" fshmn.lab.client.ConcurrencyDemo @Rest
    }
}
