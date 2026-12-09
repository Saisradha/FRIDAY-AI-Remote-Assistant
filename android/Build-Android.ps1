param([string]$Sdk = $env:ANDROID_HOME, [string]$Java = $env:JAVA_HOME)
$ErrorActionPreference = 'Stop'
if (-not $Sdk) { $Sdk = Join-Path $env:USERPROFILE 'AppData\Local\Android\Sdk' }
if (-not $Java) { $Java = Join-Path $env:ProgramFiles 'Android\Android Studio\jbr' }
$env:JAVA_HOME = $Java
$tools = Join-Path $Sdk 'build-tools\36.0.0'
$androidJar = Join-Path $Sdk 'platforms\android-36\android.jar'
$aapt = Join-Path $tools 'aapt2.exe'
$javac = Join-Path $Java 'bin\javac.exe'
$jar = Join-Path $Java 'bin\jar.exe'
$keytool = Join-Path $Java 'bin\keytool.exe'
$d8 = Join-Path $tools 'd8.bat'
$zipalign = Join-Path $tools 'zipalign.exe'
$sign = Join-Path $tools 'apksigner.bat'
foreach ($p in @($androidJar,$aapt,$javac,$jar,$keytool,$d8,$zipalign,$sign)) { if (-not (Test-Path -LiteralPath $p -PathType Leaf)) { throw "Required tool missing: $p" } }
function Run-Native([string]$File, [string[]]$Arguments) { & $File @Arguments; if ($LASTEXITCODE -ne 0) { throw "Build step failed: $(Split-Path -Leaf $File) ($LASTEXITCODE)" } }
$source = Join-Path $PSScriptRoot 'app\src\main'
$out = Join-Path $PSScriptRoot 'build\standalone'
$classes = Join-Path $out 'classes'
$dex = Join-Path $out 'dex'
foreach ($dir in @($out,$classes,$dex)) { New-Item -ItemType Directory -Path $dir -Force | Out-Null }
$manifest = Join-Path $out 'AndroidManifest.xml'
$xml = [IO.File]::ReadAllText((Join-Path $source 'AndroidManifest.xml')).Replace('<manifest xmlns:', '<manifest package="com.jarvislink.mobile" xmlns:').Replace('<application android:label=', '<application android:extractNativeLibs="true" android:debuggable="true" android:label=')
[IO.File]::WriteAllText($manifest,$xml,[Text.UTF8Encoding]::new($false))
$compiled = Join-Path $out 'resources.zip'
$unsigned = Join-Path $out 'unsigned.apk'
$aligned = Join-Path $out 'aligned.apk'
$signed = Join-Path $out 'FRIDAY-Android.apk'
$zxing = Join-Path $PSScriptRoot 'app\libs\zxing-core-3.5.4.jar'
$libs=Join-Path $PSScriptRoot 'app\libs'
$assetDir=Join-Path $source 'assets'
$native=Join-Path $out 'native'
$entries=@()
$runtimeJars=@()
foreach($name in @('vosk-android-0.3.75','jna-5.18.1')){
 $a=Join-Path $libs ($name+'.aar')
 $dest=Join-Path $out $name
 New-Item -ItemType Directory -Path $dest,$native -Force | Out-Null
 Run-Native 'tar.exe' @('-xf',$a,'-C',$dest,'classes.jar','jni')
 $runtimeJars+=Join-Path $dest 'classes.jar'
 foreach($abi in @('arm64-v8a','armeabi-v7a','x86_64','x86')){
   $path=Join-Path $native ('lib\'+$abi)
   New-Item -ItemType Directory -Path $path -Force | Out-Null
   $lib=if($name.StartsWith('jna')){'libjnidispatch.so'}else{'libvosk.so'}
   Copy-Item -LiteralPath (Join-Path $dest ('jni\'+$abi+'\'+$lib)) -Destination $path -Force
 }
}
$javaClasses = Join-Path $out 'classes.jar'
$sources = @(Get-ChildItem -LiteralPath (Join-Path $source 'java') -Filter '*.java' -Recurse -File | Select-Object -ExpandProperty FullName)
Run-Native $aapt @('compile','--dir',(Join-Path $source 'res'),'-o',$compiled)
Run-Native $aapt @('link','-o',$unsigned,'-I',$androidJar,'--manifest',$manifest,'--min-sdk-version','31','--target-sdk-version','35','--version-code','7','--version-name','0.7','-A',$assetDir,$compiled)
Run-Native $javac (@('--release','17','-encoding','UTF-8','-classpath',("$androidJar;$zxing;"+($runtimeJars -join ';')),'-d',$classes) + $sources)
Run-Native $jar @('--create','--file',$javaClasses,'-C',$classes,'.')
Run-Native $d8 (@('--min-api','31','--lib',$androidJar,'--output',$dex,$javaClasses,$zxing)+$runtimeJars)
$dexArgs=@()
foreach($f in (Get-ChildItem $dex -Filter 'classes*.dex' -File)){$dexArgs+=@('-C',$dex,$f.Name)}
Run-Native $jar (@('--update','--file',$unsigned,'-C',$native,'lib')+$dexArgs)
Run-Native $zipalign @('-f','4',$unsigned,$aligned)
$key = Join-Path $out 'debug.jks'
if (-not (Test-Path -LiteralPath $key -PathType Leaf)) { Run-Native $keytool @('-genkeypair','-keystore',$key,'-storetype','JKS','-storepass','android','-keypass','android','-alias','androiddebugkey','-keyalg','RSA','-keysize','2048','-validity','10000','-dname','CN=Android Debug,O=Android,C=US') }
Run-Native $sign @('sign','--ks',$key,'--ks-key-alias','androiddebugkey','--ks-pass','pass:android','--key-pass','pass:android','--out',$signed,$aligned)
Run-Native $sign @('verify','--verbose',$signed)
Get-Item -LiteralPath $signed | Select-Object FullName, Length