$ErrorActionPreference = "Stop"

$ProjectDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$SdkDir = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } elseif ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT } else { "$env:LOCALAPPDATA\Android\Sdk" }
$BuildTools = "$SdkDir\build-tools\34.0.0"
$AndroidJar = "$SdkDir\platforms\android-34\android.jar"

$BuildDir = "$ProjectDir\build"
$GenDir = "$BuildDir\gen"
$ClassesDir = "$BuildDir\classes"
$DexDir = "$BuildDir\dex"
$OutApk = "$ProjectDir\ble_spp_debug.apk"

if (Test-Path $BuildDir) { Remove-Item -Recurse -Force $BuildDir }
New-Item -ItemType Directory -Force -Path $GenDir, $ClassesDir, $DexDir | Out-Null

Write-Host "[1/5] Compiling resources & linking manifest with aapt2..."
$ResDir = "$ProjectDir\app\src\main\res"
$LinkArgs = @("link", "-I", $AndroidJar, "--manifest", "$ProjectDir\app\src\main\AndroidManifest.xml", "--java", $GenDir, "-o", "$BuildDir\base.apk")
if (Test-Path $ResDir) {
    & "$BuildTools\aapt2.exe" compile --dir $ResDir -o "$BuildDir\res.zip"
    $LinkArgs += "$BuildDir\res.zip"
}
& "$BuildTools\aapt2.exe" @LinkArgs

Write-Host "[2/5] Compiling Java sources..."
$JavaFiles = Get-ChildItem -Path "$ProjectDir\app\src\main\java", $GenDir -Recurse -Filter "*.java" | ForEach-Object { $_.FullName }
& javac -source 11 -target 11 -encoding UTF-8 -classpath $AndroidJar -d $ClassesDir $JavaFiles

Write-Host "[3/5] Converting classes to DEX with d8..."
$ClassFiles = Get-ChildItem -Path $ClassesDir -Recurse -Filter "*.class" | ForEach-Object { $_.FullName }
& "$BuildTools\d8.bat" --lib $AndroidJar --min-api 26 --output $DexDir $ClassFiles

Write-Host "[4/5] Packaging classes.dex into APK..."
Copy-Item "$BuildDir\base.apk" "$BuildDir\unsigned.apk"
& jar uf "$BuildDir\unsigned.apk" -C $DexDir classes.dex

& "$BuildTools\zipalign.exe" -f -p 4 "$BuildDir\unsigned.apk" "$BuildDir\aligned.apk"

Write-Host "[5/5] Signing APK..."
$Keystore = "$ProjectDir\debug.keystore"
if (-not (Test-Path $Keystore)) {
    & keytool -genkeypair -v -keystore $Keystore -storepass android -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US" | Out-Null
}
& "$BuildTools\apksigner.bat" sign --ks $Keystore --ks-pass pass:android --key-pass pass:android --out $OutApk "$BuildDir\aligned.apk"

Write-Host "Build succeeded: $OutApk"
