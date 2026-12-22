#Requires -RunAsAdministrator
$ErrorActionPreference = 'Stop'
Write-Host 'Dashboard user: mahlin'
Get-Content -LiteralPath (Join-Path $env:ProgramData 'MAHLIN\Server\dashboard-password.txt')
