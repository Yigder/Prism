# Names the installer "Prism Music" where Windows shows it: the app list's entry (ProductName) and the Start menu and
# desktop shortcuts. jpackage takes all three from packageName, which also names Prism.exe, Prism.cfg and the ProgIDs
# and paths that point at them, so packageName stays "Prism" and the finished MSI's tables are changed instead
# (build.gradle.kts, after packageMsi). The upgrade code, the folder and the files are left as jpackage wrote them.
param([Parameter(Mandatory)][string]$Msi, [Parameter(Mandatory)][string]$Title)
$ErrorActionPreference = 'Stop'

function Invoke-Com($object, [string]$member, [string]$kind, [object[]]$arguments) {
    $object.GetType().InvokeMember($member, $kind, $null, $object, $arguments)
}

$installer = New-Object -ComObject WindowsInstaller.Installer
$db = Invoke-Com $installer 'OpenDatabase' 'InvokeMethod' @($Msi, 1)

function Invoke-Sql([string]$sql) {
    $view = Invoke-Com $db 'OpenView' 'InvokeMethod' @($sql)
    Invoke-Com $view 'Execute' 'InvokeMethod' $null | Out-Null
    $rows = 0
    if ($sql -like 'SELECT*') { while ($null -ne (Invoke-Com $view 'Fetch' 'InvokeMethod' $null)) { $rows++ } }
    Invoke-Com $view 'Close' 'InvokeMethod' $null | Out-Null
    [void][Runtime.InteropServices.Marshal]::FinalReleaseComObject($view)
    $rows
}

# A shortcut's name is "8.3 name|long name".
$link = "PRISMM~1|$Title"
Invoke-Sql "UPDATE ``Property`` SET ``Value``='$Title' WHERE ``Property``='ProductName'" | Out-Null
Invoke-Sql "UPDATE ``Shortcut`` SET ``Name``='$link' WHERE ``Name``='Prism'" | Out-Null

$products = Invoke-Sql "SELECT ``Value`` FROM ``Property`` WHERE ``Property``='ProductName' AND ``Value``='$Title'"
$shortcuts = Invoke-Sql "SELECT ``Shortcut`` FROM ``Shortcut`` WHERE ``Name``='$link'"
# The Start menu's and the desktop's. Anything else means jpackage writes the MSI another way now: stop the build.
if ($products -ne 1 -or $shortcuts -ne 2) { throw "name-msi: $products product name and $shortcuts shortcuts in $Msi" }

# The file's own description, which Explorer shows: PID_SUBJECT.
$summary = Invoke-Com $db 'SummaryInformation' 'GetProperty' @(1)
Invoke-Com $summary 'Property' 'SetProperty' @(3, $Title) | Out-Null
Invoke-Com $summary 'Persist' 'InvokeMethod' $null | Out-Null
Invoke-Com $db 'Commit' 'InvokeMethod' $null | Out-Null
"name-msi: $Msi is `"$Title`""
