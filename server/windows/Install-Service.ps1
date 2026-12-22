#Requires -RunAsAdministrator
$ErrorActionPreference = 'Stop'
$service = 'MAHLINServer'
$program = Join-Path $env:ProgramFiles 'MAHLIN Server'
$data = Join-Path $env:ProgramData 'MAHLIN\Server'
if (Get-Service -Name $service -ErrorAction SilentlyContinue) {
    throw 'MAHLINServer is already installed. Stop/uninstall it first; ledger data will remain.'
}
if (Get-NetTCPConnection -LocalPort 8787 -State Listen -ErrorAction SilentlyContinue) {
    throw 'Port 8787 is in use. Stop the previous portable MAHLIN instance first.'
}
foreach ($file in @('MAHLIN-Service.exe','MAHLIN-Server\MAHLIN-Server.exe')) {
    if (!(Test-Path -LiteralPath (Join-Path $PSScriptRoot $file))) {throw "Missing $file. Extract the complete archive."}
}
$parent = Split-Path $data
foreach ($dir in @($parent, $data, $program)) {
    if ((Test-Path -LiteralPath $dir) -and ((Get-Item -LiteralPath $dir -Force).Attributes -band [IO.FileAttributes]::ReparsePoint)) {
        throw "Refusing a redirected installation/data directory: $dir"
    }
}
New-Item -ItemType Directory -Force $parent | Out-Null
& icacls.exe $parent /inheritance:r /grant:r '*S-1-5-18:(OI)(CI)F' '*S-1-5-32-544:(OI)(CI)F' '*S-1-5-19:(OI)(CI)RX' | Out-Null
if ($LASTEXITCODE -ne 0) {throw 'Cannot secure service parent directory.'}
New-Item -ItemType Directory -Force $data | Out-Null
# Only SYSTEM, Administrators and the low-privilege LocalService identity can access the service ledger/password.
& icacls.exe $data /inheritance:r /grant:r '*S-1-5-18:(OI)(CI)F' '*S-1-5-32-544:(OI)(CI)F' '*S-1-5-19:(OI)(CI)M' | Out-Null
if ($LASTEXITCODE -ne 0) {throw 'Cannot secure the service data directory.'}
Add-Type -AssemblyName System.Security
$vault=Join-Path $data 'dashboard.dpapi'
$old=Join-Path $data 'dashboard-password.txt'
$scope=[System.Security.Cryptography.DataProtectionScope]::LocalMachine
if (!(Test-Path -LiteralPath $vault)) {
    $bytes=New-Object byte[] 32
    $rng=[Security.Cryptography.RandomNumberGenerator]::Create()
    try {$rng.GetBytes($bytes)} finally {$rng.Dispose()}
    $token=[Convert]::ToBase64String($bytes).TrimEnd('=').Replace('+','-').Replace('/','_')
    $blob=[System.Security.Cryptography.ProtectedData]::Protect([Text.Encoding]::UTF8.GetBytes($token),$null,$scope)
    $temp=Join-Path $data ([Guid]::NewGuid().ToString('N'))
    [IO.File]::WriteAllBytes($temp,$blob)
    [IO.File]::Move($temp,$vault)
}
$check=[Text.Encoding]::UTF8.GetString([Security.Cryptography.ProtectedData]::Unprotect([IO.File]::ReadAllBytes($vault),$null,$scope))
if ($check -cnotmatch '^[A-Za-z0-9_-]{43}$') {throw 'Invalid dashboard credential'}
if (Test-Path -LiteralPath $old) {Remove-Item -LiteralPath $old}
if (Test-Path -LiteralPath $program) {
    if (!(Test-Path -LiteralPath (Join-Path $program 'MAHLIN-managed-install.txt'))) {throw "Installation path already exists: $program"}
    Move-Item -LiteralPath $program -Destination ($program+'.backup-'+[Guid]::NewGuid().ToString('N'))
}
New-Item -ItemType Directory -Force $program | Out-Null
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'MAHLIN-Server') -Destination $program -Recurse
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'MAHLIN-Service.exe') -Destination $program
foreach ($item in @('Uninstall-Service.ps1','Get-Dashboard-Password.ps1','Open-Dashboard.cmd','README.fa.md')) {
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot $item) -Destination $program
}
Set-Content -LiteralPath (Join-Path $program 'MAHLIN-managed-install.txt') -Value 'MAHLIN Service managed install'
$bin = '"' + (Join-Path $program 'MAHLIN-Service.exe') + '"'
New-Service -Name $service -BinaryPathName $bin -DisplayName 'MAHLIN Crypto AI Server' -Description 'Private Toobit paper-trading and web dashboard' -StartupType Automatic | Out-Null
try {
    & sc.exe config $service obj= 'NT AUTHORITY\LocalService' | Out-Null
    if ($LASTEXITCODE -ne 0) {throw 'Cannot configure LocalService account.'}
    & sc.exe failure $service reset= 86400 actions= restart/10000/restart/30000/restart/60000 | Out-Null
    if ($LASTEXITCODE -ne 0) {throw 'Cannot configure service recovery.'}
    & sc.exe failureflag $service 1 | Out-Null
    if ($LASTEXITCODE -ne 0) {throw 'Cannot enable recovery actions.'}
    $info=Get-CimInstance Win32_Service -Filter "Name='$service'"
    if ($info.StartName -notmatch 'LocalService$') {throw 'Unexpected service account. Refusing to start.'}
    Start-Service -Name $service
    $ready=$false
    for($i=0;$i -lt 30;$i++){
        try {
            Invoke-WebRequest -Uri 'http://127.0.0.1:8787/api/state' -UseBasicParsing -TimeoutSec 2 | Out-Null
        } catch {
            if ($_.Exception.Response -and [int]$_.Exception.Response.StatusCode -eq 401) {$ready=$true;break}
        }
        Start-Sleep -Seconds 1
    }
    if (!$ready) {throw "Service did not respond. Inspect $data\service.log"}
} catch {
    Stop-Service -Name $service -ErrorAction SilentlyContinue
    & sc.exe delete $service | Out-Null
    throw
}
Write-Host 'MAHLIN runs automatically at boot, before sign-in.'
Write-Host 'Dashboard: http://127.0.0.1:8787/'
Write-Host 'User: mahlin'
Write-Host "Use Get-Dashboard-Password.ps1 (Administrator)."
