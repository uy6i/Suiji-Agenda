$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$true
Set-Location $PSScriptRoot
$b=(Resolve-Path ../.k90build).Path
$bt="$b\tools\android-15"
$android="$b\sdk\android-35\android.jar"
$kt="$b\kt\kotlinc"
$j=(Get-ChildItem "$b\jdk*\*\bin\java.exe" | Select-Object -First 1).DirectoryName
$env:JAVA_HOME=Split-Path $j
$env:Path="$j;$env:Path"
$out="$b\out"
New-Item -ItemType Directory -Force $out | Out-Null
& "$bt\aapt2.exe" compile --dir res -o "$out\res.zip"
& "$bt\aapt2.exe" link -I ../.k90build/sdk/android-35/android.jar --manifest AndroidManifest.xml -o "$out\base.apk" "$out\res.zip"
& "$j\java.exe" '-Dfile.encoding=UTF-8' -cp "$kt\lib\*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -kotlin-home $kt -jvm-target 1.8 -classpath "$android;$b\okhttp4.jar;$b\okio3.jar;$b\voice14\classes.jar" -d "$out\app.jar" Main.kt Brain.kt Calendar.kt Media.kt Wire.kt Feishu.kt Notes.kt SyncUi.kt NoteService.kt Design.kt Sheets.kt Library.kt Direct.kt Models.kt Setup.kt LocalVoice.kt Recording.kt
& "$j\java.exe" '-Dfile.encoding=UTF-8' -cp "$kt\lib\*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -kotlin-home $kt -jvm-target 1.8 -classpath "$out\app.jar;$b\json-test.jar;$android;$b\okhttp4.jar;$b\okio3.jar;$b\voice14\classes.jar" -d "$out\tests.jar" Check.kt
& "$j\java.exe" -cp "$out\tests.jar;$out\app.jar;$kt\lib\kotlin-stdlib.jar;$b\json-test.jar;$android;$b\okhttp4.jar;$b\okio3.jar;$b\voice14\classes.jar" cn.suiji.agenda.CheckKt
& "$j\java.exe" -cp "$b\r8.jar" com.android.tools.r8.D8 --release --min-api 28 --lib $android --output $out "$out\app.jar" "$kt\lib\kotlin-stdlib.jar" "$b\okhttp4.jar" "$b\okio3.jar" "$b\voice14\classes.jar"
$stage="$b\voice14\stage"
New-Item -ItemType Directory -Force "$stage\lib\arm64-v8a","$stage\assets\voice" | Out-Null
Copy-Item "$b\voice14\jni\arm64-v8a\libonnxruntime.so","$b\voice14\jni\arm64-v8a\libsherpa-onnx-jni.so" "$stage\lib\arm64-v8a"
$voice="$b\voice14\sherpa-onnx-streaming-zipformer-small-ctc-zh-int8-2025-04-01"
Copy-Item "$voice\model.int8.onnx","$voice\tokens.txt" "$stage\assets\voice"
& "$j\jar.exe" uf "$out\base.apk" -C $out classes.dex -C $stage lib -C $stage assets
& "$bt\zipalign.exe" -f 4 "$out\base.apk" "$out\aligned.apk"
$pass="$b\suiji-public-sign.txt"
$store="$b\suiji-public.p12"
if(!(Test-Path $store)){
 [Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32)) | Set-Content -Encoding ascii $pass
 & "$j\keytool.exe" -genkeypair -keystore $store -storepass:file $pass -keyalg RSA -keysize 3072 -alias agenda -validity 12000 -dname 'CN=Suiji Agenda'
}
New-Item -Type Directory -Force dist | Out-Null
$apk="$PSScriptRoot\dist\Suiji-1.4.apk"
& "$j\java.exe" -jar "$bt\lib\apksigner.jar" sign --ks $store --ks-pass "file:$pass" --out $apk "$out\aligned.apk"
& "$j\java.exe" -jar "$bt\lib\apksigner.jar" verify --verbose $apk
& "$bt\aapt.exe" dump badging dist/Suiji-1.4.apk | Select-Object -First 10


