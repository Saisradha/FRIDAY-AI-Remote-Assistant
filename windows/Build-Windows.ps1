
$ErrorActionPreference='Stop'
$csc=Join-Path $env:WINDIR 'Microsoft.NET\Framework64\v4.0.30319\csc.exe'
if(!(Test-Path -LiteralPath $csc)){throw '.NET Framework C# compiler is missing.'}
foreach($pair in @(@('DesktopHelper.cs','DesktopHelper.exe','exe'),@('JarvisLink.cs','JarvisLink.exe','winexe'))){
 $out=Join-Path $PSScriptRoot $pair[1]
 $brandArgs=@()
 if($pair[2] -eq 'winexe'){
   $icon=Join-Path $PSScriptRoot 'Friday.ico'
   $brandArgs=@("/win32icon:$icon","/resource:$icon,Friday.ico")
 }
 & $csc @brandArgs /nologo "/target:$($pair[2])" /reference:System.Drawing.dll /reference:System.Windows.Forms.dll "/out:$out" (Join-Path $PSScriptRoot $pair[0])
 if($LASTEXITCODE){throw "Compilation failed: $($pair[0])"}
}
'FRIDAY Windows executables built.'
