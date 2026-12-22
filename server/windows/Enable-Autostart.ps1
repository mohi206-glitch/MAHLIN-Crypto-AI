$ErrorActionPreference = 'Stop'
$exe = Join-Path $PSScriptRoot 'MAHLIN-Server\MAHLIN-Server.exe'
if (!(Test-Path -LiteralPath $exe)) { throw 'Keep this script next to the MAHLIN-Server folder.' }
$task = 'MAHLIN Server 2.8'
$action = New-ScheduledTaskAction -Execute $exe -WorkingDirectory (Split-Path $exe)
$user = [Security.Principal.WindowsIdentity]::GetCurrent().Name
$trigger = New-ScheduledTaskTrigger -AtLogOn -User $user
$settings = New-ScheduledTaskSettingsSet -RestartCount 3 -RestartInterval (New-TimeSpan -Minutes 1) -ExecutionTimeLimit ([TimeSpan]::Zero) -MultipleInstances IgnoreNew -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries
Register-ScheduledTask -TaskName $task -Action $action -Trigger $trigger -Settings $settings -User $user -RunLevel Limited -Force | Out-Null
Write-Host "MAHLIN will start when $user signs into Windows. To remove: Unregister-ScheduledTask -TaskName '$task'"
