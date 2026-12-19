# description: adds the network port for dScript boards to an installed dScript IDE (tested with 4.16)
#   install / change boards: .\install.ps1 -Boards 'TESTBOARD=192.168.28.185:8899,KELLER=192.168.28.x:8899'
#   remove:                  .\install.ps1 -Remove
#   Needs administrator rights for "C:\Program Files". Run it again after an update of the IDE.
param(
    [string]$Boards = 'TESTBOARD=192.168.28.185:8899',
    [string]$IdePath = 'C:\Program Files\dScript',
    [switch]$Remove
)
$ErrorActionPreference = 'Stop'
$cfg = Join-Path $IdePath 'app\dScript.cfg'
$lib = Join-Path $IdePath 'app\lib'
$jar = 'dscript-network-port.jar'

if (-not (Test-Path $cfg)) { throw "dScript IDE not found in $IdePath - install it first." }
$serial = @(Get-ChildItem $lib -Filter 'jSerialComm-*.jar')
if ($serial.Count -ne 1) { throw "Expected one jSerialComm jar in $lib, found $($serial.Count)." }
if (-not $Remove -and $Boards -notmatch '^[\w-]+=[\w.-]+:\d+(,[\w-]+=[\w.-]+:\d+)*$') { throw "Boards must look like NAME=host:port,NAME=host:port" }

# Always start from the settings without our lines, so the script can run more than once.
$lines = @([IO.File]::ReadAllLines($cfg) | Where-Object { $_ -notmatch 'dscript-network-port\.jar|-Ddscript\.(net|serial)=' })
if (-not $Remove) {
    if (($lines -notcontains '[Application]') -or ($lines -notcontains '[JavaOptions]')) { throw "Unknown format of $cfg" }
    $lines = foreach ($l in $lines) {
        $l
        if ($l -eq '[Application]') { "app.classpath=`$APPDIR\lib\$jar" }   # must come before the original library
        if ($l -eq '[JavaOptions]') { "java-options=-Ddscript.net=$Boards"; "java-options=-Ddscript.serial=`$APPDIR\lib\$($serial[0].Name)" }
    }
    Copy-Item (Join-Path $PSScriptRoot $jar) $lib -Force
}
[IO.File]::WriteAllLines($cfg, [string[]]$lines)
if ($Remove) {
    Remove-Item (Join-Path $lib $jar) -ErrorAction SilentlyContinue
    'Network port removed. Restart the IDE.'
} else { "Network port installed for: $Boards. Restart the IDE." }
