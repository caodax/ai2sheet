param(
    [string]$Task = 'assembleRelease',
    [string]$LogName = 'build.log',
    [string]$Extra = ''
)
$ErrorActionPreference = 'Continue'
$root = 'C:\AI听歌成谱'
$drive = $null
foreach ($d in @('X','Y','Z','W','V','U')) {
    if (Test-Path "${d}:\android\settings.gradle.kts") { $drive = "${d}:"; break }
    if (-not (Test-Path "${d}:\")) {
        & subst "${d}:" $root
        if (Test-Path "${d}:\android\settings.gradle.kts") { $drive = "${d}:"; break }
    }
}
if (-not $drive) { Write-Output 'SUBST_FAILED'; exit 90 }

$env:JAVA_HOME = 'C:\AndTools\jdk17'
$env:ANDROID_HOME = 'C:\AndTools\sdk'
$env:ANDROID_SDK_ROOT = 'C:\AndTools\sdk'
$env:ANDROID_USER_HOME = 'C:\AndTools\android-home'
$env:GRADLE_USER_HOME = 'D:\AndTools\gradle-home'
$env:TEMP = 'D:\AndTools\tmp'
$env:TMP = 'D:\AndTools\tmp'
$env:GRADLE_OPTS = '-Xmx2048m -Dfile.encoding=UTF-8 -Djava.io.tmpdir=D:/AndTools/tmp'
New-Item -ItemType Directory -Force -Path 'D:\AndTools\tmp','D:\AndTools\gradle-home','C:\AndTools\android-home' | Out-Null
$env:PATH = "C:\AndTools\jdk17\bin;C:\AndTools\sdk\platform-tools;C:\AndTools\sdk\build-tools\34.0.0;C:\AndTools\gradle-dist\gradle-8.9\bin;$env:PATH"

$logDir = "$root\logs"
New-Item -ItemType Directory -Force -Path $logDir | Out-Null
$log = Join-Path $logDir $LogName
Set-Location "$drive\android"

"{0} START task={1}" -f (Get-Date -Format 'HH:mm:ss'), $Task | Out-File -FilePath $log -Encoding utf8
$gargs = @('-p', "$drive\android", '--no-daemon', '--no-watch-fs', '--console=plain', '--stacktrace')
$gargs += $Task.Split(' ')
if ($Extra) { $gargs += $Extra.Split(' ') }
& 'C:\AndTools\gradle-dist\gradle-8.9\bin\gradle.bat' @gargs 2>&1 | Out-File -FilePath $log -Append -Encoding utf8
$code = $LASTEXITCODE
"{0} END exit={1}" -f (Get-Date -Format 'HH:mm:ss'), $code | Out-File -FilePath $log -Append -Encoding utf8
"EXIT=$code"
"LOG=$log"
