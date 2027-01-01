param(
    [string]$RpkPath = "",
    [string]$KeystorePath = "",
    [switch]$DebugSign
)

$ErrorActionPreference = "Stop"

$Root = Split-Path -Parent $MyInvocation.MyCommand.Path
$Sdk = "$env:LOCALAPPDATA\Android\Sdk"
$BuildTools = "$Sdk\build-tools\36.0.0"
$AndroidJar = "$Sdk\platforms\android-36\android.jar"

$Aapt2 = "$BuildTools\aapt2.exe"
$D8 = "$BuildTools\d8.bat"
$Zipalign = "$BuildTools\zipalign.exe"
$Apksigner = "$BuildTools\apksigner.bat"

foreach ($tool in @($Aapt2, $D8, $Zipalign, $Apksigner, $AndroidJar)) {
    if (-not (Test-Path $tool)) {
        throw "Missing Android SDK tool: $tool"
    }
}

$BuildDir = "$Root\build"
$DistDir = "$Root\dist"
$AssetsDir = "$BuildDir\assets"
$ClassesDir = "$BuildDir\classes"
$TestClassesDir = "$BuildDir\test-classes"
$GenDir = "$BuildDir\gen"
$DexDir = "$BuildDir\dex"
$ResFlatDir = "$BuildDir\res-flat"

Remove-Item -Recurse -Force $BuildDir -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force -Path $AssetsDir, $ClassesDir, $TestClassesDir, $GenDir, $DexDir, $ResFlatDir, $DistDir | Out-Null

# 1. Run desktop JDK 17 unit tests on pure-Java Band9Protocol & BatteryStats
Write-Host "[1/7] Running Band9Protocol & BatteryStats unit tests..."
javac -encoding UTF-8 --release 11 -d $TestClassesDir `
    "$Root\src\com\rafif\band9manager\Band9Protocol.java" `
    "$Root\src\com\rafif\band9manager\BatteryStats.java" `
    "$Root\tests\Band9ProtocolTest.java"
if ($LASTEXITCODE -ne 0) { throw "Test compilation failed" }
java -cp $TestClassesDir Band9ProtocolTest "$RpkPath"
if ($LASTEXITCODE -ne 0) { throw "Band9ProtocolTest failed" }

# 2. Optional bundled .rpk asset (none by default; zero personal keys/logs!)
if ($RpkPath -and (Test-Path $RpkPath)) {
    Write-Host "[2/7] Staging bundled .rpk asset: $(Split-Path -Leaf $RpkPath)"
    Copy-Item -Force $RpkPath "$AssetsDir\bundled.rpk"
} else {
    Write-Host "[2/7] No default .rpk supplied; building clean manager APK"
}

# 3. Compile Android resources with aapt2
Write-Host "[3/7] Compiling resources with aapt2..."
& $Aapt2 compile --dir "$Root\res" -o "$ResFlatDir\res.zip"
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed" }

& $Aapt2 link `
    -o "$BuildDir\base.apk" `
    -I $AndroidJar `
    --manifest "$Root\AndroidManifest.xml" `
    -A $AssetsDir `
    --java $GenDir `
    "$ResFlatDir\res.zip"
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

# 4. Compile Java sources + convert to DEX with d8
Write-Host "[4/7] Compiling Java & DEX..."
$JavaFiles = @(
    Get-ChildItem "$Root\src" -Recurse -Filter "*.java" | ForEach-Object { $_.FullName }
    Get-ChildItem $GenDir -Recurse -Filter "*.java" | ForEach-Object { $_.FullName }
)
javac -encoding UTF-8 --release 11 -classpath $AndroidJar -d $ClassesDir $JavaFiles
if ($LASTEXITCODE -ne 0) { throw "javac failed" }

$ClassFiles = Get-ChildItem $ClassesDir -Recurse -Filter "*.class" | ForEach-Object { $_.FullName }
& $D8 --min-api 26 --lib $AndroidJar --output $DexDir $ClassFiles
if ($LASTEXITCODE -ne 0) { throw "d8 failed" }

# 5. Inject classes.dex into APK + zipalign
Write-Host "[5/7] Packaging & zipaligning APK..."
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::Open("$BuildDir\base.apk", [System.IO.Compression.ZipArchiveMode]::Update)
try {
    $existing = $zip.GetEntry("classes.dex")
    if ($existing) { $existing.Delete() }
    [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, "$DexDir\classes.dex", "classes.dex", [System.IO.Compression.CompressionLevel]::Optimal) | Out-Null
} finally {
    $zip.Dispose()
}

& $Zipalign -f 4 "$BuildDir\base.apk" "$BuildDir\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "zipalign failed" }

# 6. Sign APK (persistent release keystore outside git by default; -DebugSign opts into debug.keystore)
$OutApk = "$DistDir\Band9Manager.apk"
$AndroidUserDir = Join-Path $env:USERPROFILE ".android"
New-Item -ItemType Directory -Force -Path $AndroidUserDir | Out-Null
$Utf8NoBom = New-Object System.Text.UTF8Encoding($false)

if ($DebugSign) {
    Write-Host "[6/7] Signing APK with debug keystore (-DebugSign)..."
    $Ks = Join-Path $AndroidUserDir "debug.keystore"
    if (-not (Test-Path $Ks)) {
        keytool -genkeypair -v -keystore $Ks -storepass android -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US" | Out-Null
        if ($LASTEXITCODE -ne 0) { throw "keytool failed" }
    }
    & $Apksigner sign --ks $Ks --ks-key-alias androiddebugkey --ks-pass pass:android --key-pass pass:android --out $OutApk "$BuildDir\aligned.apk"
    if ($LASTEXITCODE -ne 0) { throw "apksigner sign failed" }
} else {
    if ($KeystorePath) {
        $Ks = $KeystorePath
    } elseif ($env:BAND9_KEYSTORE) {
        $Ks = $env:BAND9_KEYSTORE
    } else {
        $Ks = Join-Path $AndroidUserDir "band9manager-release.jks"
    }
    $Alias = if ($env:BAND9_KEY_ALIAS) { $env:BAND9_KEY_ALIAS } else { "band9manager" }
    $PassFile = "$Ks.pass"

    if ($env:BAND9_KEYSTORE_PASS) {
        $KsPass = $env:BAND9_KEYSTORE_PASS
    } elseif (Test-Path $PassFile) {
        $KsPass = ([System.IO.File]::ReadAllText($PassFile, $Utf8NoBom)).Trim()
    } else {
        if (Test-Path $Ks) {
            throw "Release keystore exists at $Ks but no BAND9_KEYSTORE_PASS env var or $PassFile found."
        }
        $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
        $chars = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789"
        $bytes = New-Object byte[] 24
        $rng.GetBytes($bytes)
        $sb = New-Object System.Text.StringBuilder 24
        for ($i = 0; $i -lt 24; $i++) {
            [void]$sb.Append($chars[$bytes[$i] % $chars.Length])
        }
        $KsPass = $sb.ToString()
        $rng.Dispose()
        $ksDir = Split-Path -Parent $Ks
        if ($ksDir) { New-Item -ItemType Directory -Force -Path $ksDir | Out-Null }
        [System.IO.File]::WriteAllText($PassFile, $KsPass, $Utf8NoBom)
    }

    $env:BAND9_KS_PASS_TMP = $KsPass
    try {
        if (-not (Test-Path $Ks)) {
            Write-Host "[6/7] Generating persistent release keystore at $Ks..."
            keytool -genkeypair -keystore $Ks -storepass:env BAND9_KS_PASS_TMP -alias $Alias -keypass:env BAND9_KS_PASS_TMP -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Band9 Manager,OU=Release,O=Rafif,C=ID" | Out-Null
            if ($LASTEXITCODE -ne 0) { throw "keytool release generation failed" }
        } else {
            Write-Host "[6/7] Signing APK with release keystore..."
        }
        & $Apksigner sign --ks $Ks --ks-key-alias $Alias --ks-pass env:BAND9_KS_PASS_TMP --key-pass env:BAND9_KS_PASS_TMP --out $OutApk "$BuildDir\aligned.apk"
        if ($LASTEXITCODE -ne 0) { throw "apksigner sign failed" }
    } finally {
        Remove-Item Env:BAND9_KS_PASS_TMP -ErrorAction SilentlyContinue
    }
}

& $Apksigner verify --print-certs $OutApk
if ($LASTEXITCODE -ne 0) { throw "apksigner verify failed" }

$size = (Get-Item $OutApk).Length
$sha256 = (Get-FileHash $OutApk -Algorithm SHA256).Hash.ToLowerInvariant()
Write-Host "BUILD SUCCESS: $OutApk ($size bytes, sha256=$sha256)"

# 7. Auto-sync release APK & catalog.json metadata into docs/ (skip on -DebugSign)
if ($DebugSign) {
    Write-Host "[7/7] Skipping docs/ sync (-DebugSign enabled)"
} else {
    Write-Host "[7/7] Syncing release APK to docs/downloads/..."
    $DocsDownloads = "$Root\docs\downloads"
    New-Item -ItemType Directory -Force -Path $DocsDownloads | Out-Null
    Copy-Item -Force $OutApk "$DocsDownloads\Band9Manager.apk"

    $CatalogPath = "$Root\docs\data\catalog.json"
    if (Test-Path $CatalogPath) {
        [xml]$manifest = Get-Content -Raw -Encoding UTF8 "$Root\AndroidManifest.xml"
        $nsAndroid = "http://schemas.android.com/apk/res/android"
        $verName = $manifest.manifest.GetAttribute("versionName", $nsAndroid)
        $verCode = [int]$manifest.manifest.GetAttribute("versionCode", $nsAndroid)
        $updatedAt = (Get-Date).ToUniversalTime().ToString("yyyy-MM-ddTHH:mm:ssZ")

        $catalogRaw = [System.IO.File]::ReadAllText($CatalogPath, $Utf8NoBom)
        $catalogObj = $catalogRaw | ConvertFrom-Json
        if ($null -eq $catalogObj.apk) {
            throw "catalog.json missing top-level apk object"
        }
        $catalogObj.apk.version = [string]$verName
        $catalogObj.apk.versionCode = [int]$verCode
        $catalogObj.apk.sizeBytes = [int64]$size
        $catalogObj.apk.sha256 = [string]$sha256
        $catalogObj.apk.updatedAt = [string]$updatedAt
        $catalogObj.apk.downloadPath = "downloads/Band9Manager.apk"

        $tmpCatalog = "$CatalogPath.tmp"
        $jsonOut = ($catalogObj | ConvertTo-Json -Depth 12) + "`n"
        [System.IO.File]::WriteAllText($tmpCatalog, $jsonOut, $Utf8NoBom)
        Move-Item -Force $tmpCatalog $CatalogPath
        Write-Host "      Updated docs/data/catalog.json (v$verName, code=$verCode, $size bytes)"
    } else {
        Write-Host "      WARN: docs/data/catalog.json not found yet; skipped metadata sync."
    }
}
