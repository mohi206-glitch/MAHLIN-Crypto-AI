#Requires -RunAsAdministrator
$ErrorActionPreference = 'Stop'
$service='MAHLINServer'
if (Get-Service -Name $service -ErrorAction SilentlyContinue) {
    Stop-Service -Name $service
    & sc.exe delete $service
    if($LASTEXITCODE -ne 0){throw 'Service removal failed.'}
}
Write-Host 'Service removed. Program files, ledger and password were intentionally preserved.'
