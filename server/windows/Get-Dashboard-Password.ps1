#Requires -RunAsAdministrator
$ErrorActionPreference = 'Stop'
Write-Host 'Dashboard user: mahlin'
Add-Type -AssemblyName System.Security
$path=Join-Path $env:ProgramData 'MAHLIN\Server\dashboard.dpapi'
[Text.Encoding]::UTF8.GetString([Security.Cryptography.ProtectedData]::Unprotect([IO.File]::ReadAllBytes($path),$null,[Security.Cryptography.DataProtectionScope]::LocalMachine))
