param([Parameter(Mandatory=$true)][string]$SdkRoot, [Parameter(Mandatory=$true)][string]$JdkRoot)
$ErrorActionPreference = 'Stop'
$env:JAVA_HOME = $JdkRoot
$build = Join-Path $PSScriptRoot 'bridge-build'
$classes = Join-Path $build 'classes'
$dex = Join-Path $build 'dex'
New-Item -ItemType Directory -Force -Path $classes,$dex | Out-Null
& (Join-Path $JdkRoot 'bin/javac.exe') -source 8 -target 8 -cp (Join-Path $SdkRoot 'platforms/android-36/android.jar') -d $classes (Join-Path $PSScriptRoot 'bridge/jp/bulud/island/bridge/StatusBarBridge.java')
if ($LASTEXITCODE -ne 0) { throw 'Bridge Java compilation failed.' }
$inputs = @(Get-ChildItem -LiteralPath (Join-Path $classes 'jp/bulud/island/bridge') -Filter 'StatusBarBridge*.class' | ForEach-Object FullName)
& (Join-Path $SdkRoot 'build-tools/36.0.0/d8.bat') --min-api 29 --lib (Join-Path $SdkRoot 'platforms/android-36/android.jar') --output $dex @inputs
if ($LASTEXITCODE -ne 0) { throw 'Bridge dex compilation failed.' }
Compress-Archive -LiteralPath (Join-Path $dex 'classes.dex') -DestinationPath (Join-Path $build 'island-statusbar.zip') -Force
Copy-Item -LiteralPath (Join-Path $build 'island-statusbar.zip') -Destination (Join-Path $build 'island-statusbar.jar') -Force
Copy-Item -LiteralPath (Join-Path $build 'island-statusbar.jar') -Destination (Join-Path $PSScriptRoot 'app/src/main/assets/island-statusbar.jar') -Force
Write-Output 'Built event-driven status-bar bridge.'
