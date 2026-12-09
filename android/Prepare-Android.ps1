
$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
$jobs=@(
 @{url='https://repo.maven.apache.org/maven2/com/google/zxing/core/3.5.4/core-3.5.4.jar'; file='app/libs/zxing-core-3.5.4.jar'; sha='71DE5D89341B5FCF5DD89DA7F44E84D825D0E084CDF3EC77C9ABE26B0F0CEB13'},
 @{url='https://repo.maven.apache.org/maven2/com/alphacephei/vosk-android/0.3.75/vosk-android-0.3.75.aar'; file='app/libs/vosk-android-0.3.75.aar'; sha='AB2F8B91AC8051561AA325546B35FED9A68B36B8121BAC5C6FB927525C4ADFAD'},
 @{url='https://repo.maven.apache.org/maven2/net/java/dev/jna/jna/5.18.1/jna-5.18.1.aar'; file='app/libs/jna-5.18.1.aar'; sha='7F053E3EC99E14DD71259C82C1C8A02738D64A13C31226B2ACC170F3060951E0'},
 @{url='https://alphacephei.com/vosk/models/vosk-model-small-en-in-0.4.zip'; file='app/src/main/assets/voice-model.zip'; sha='20663DCAC4D5CB783A579C54D98339344A688E4EC6E1B4A4B059FD1235454CC7'}
)
foreach($job in $jobs){
 $file=Join-Path $PSScriptRoot $job.file
 if(Test-Path -LiteralPath $file){
  if((Get-FileHash -LiteralPath $file).Hash -ne $job.sha){throw "Hash mismatch for existing $($job.file); remove or replace it manually."}
  continue
 }
 New-Item -ItemType Directory -Path (Split-Path $file) -Force | Out-Null
 $pending=$file+'.download'
 try{
  & curl.exe --proto '=https' --tlsv1.2 -fLsS --retry 2 -o $pending $job.url
  if($LASTEXITCODE){throw "Download failed for $($job.file)"}
  if((Get-FileHash -LiteralPath $pending).Hash -ne $job.sha){throw "Dependency failed integrity check: $($job.file)"}
  [IO.File]::Move($pending,$file)
 }finally{if(Test-Path -LiteralPath $pending){Remove-Item -LiteralPath $pending}}
}
'Android dependencies verified.'
