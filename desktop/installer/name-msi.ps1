# Names the installer "Prism Music" where Windows shows it: the app list's entry (ProductName) and the Start menu and
# desktop shortcuts. jpackage takes all three from packageName, which also names Prism.exe, Prism.cfg and the ProgIDs
# and paths that point at them, so packageName stays "Prism" and the finished MSI's tables are changed instead
# (build.gradle.kts, after packageMsi). The upgrade code, the folder and the files are left as jpackage wrote them.
# It also has the installer keep the registry entries Prism writes for itself (below).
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
# An installer run by hand while Prism is open closes it (OK in "The following applications should be closed"). Prism is
# two processes: jpackage's Prism.exe waits for the one with the app in it, and Windows can only end a program without a
# window by force, so without this it closes neither and says it couldn't. 1: Prism is asked first and saves its things
# (Java runs AppShutdown when Windows asks); force is for what doesn't answer.
Invoke-Sql "INSERT INTO ``Property`` (``Property``, ``Value``) VALUES ('MSIRMSHUTDOWN', '1')" | Out-Null

$products = Invoke-Sql "SELECT ``Value`` FROM ``Property`` WHERE ``Property``='ProductName' AND ``Value``='$Title'"
$shortcuts = Invoke-Sql "SELECT ``Shortcut`` FROM ``Shortcut`` WHERE ``Name``='$link'"
# The Start menu's and the desktop's. Anything else means jpackage writes the MSI another way now: stop the build.
if ($products -ne 1 -or $shortcuts -ne 2) { throw "name-msi: $products product name and $shortcuts shortcuts in $Msi" }

# prism:// links and "Open with" (desktop.app.WindowsRegistration writes the same at Prism's start, for this user). Written
# by the installer too, so uninstalling takes them away again ('-': the whole key, whatever is in it) and an update puts
# them back at once. They go with Prism.exe's component. WindowsRegistrationTest compares the two lists.
$view = Invoke-Com $db 'OpenView' 'InvokeMethod' @("SELECT ``FileName``, ``Component_`` FROM ``File``")
Invoke-Com $view 'Execute' 'InvokeMethod' $null | Out-Null
$component = $null
while ($null -ne ($row = Invoke-Com $view 'Fetch' 'InvokeMethod' $null)) {
    if ((Invoke-Com $row 'StringData' 'GetProperty' @(1)).Split('|')[-1] -eq 'Prism.exe') { $component = Invoke-Com $row 'StringData' 'GetProperty' @(2) }
}
Invoke-Com $view 'Close' 'InvokeMethod' $null | Out-Null
[void][Runtime.InteropServices.Marshal]::FinalReleaseComObject($view)
if (-not $component) { throw "name-msi: no Prism.exe in $Msi" }

$script:rows = 0
# Root 1 is HKCU. No $name: the key's default value.
function Add-Reg([string]$key, $name, $value) {
    $script:rows++
    $columns = '`Registry`, `Root`, `Key`, `Component_`'; $values = "'PrismKey$($script:rows)', 1, 'Software\Classes\$key', '$component'"
    if ($name) { $columns += ', `Name`'; $values += ", '$name'" }
    if ($value) { $columns += ', `Value`'; $values += ", '$value'" }
    Invoke-Sql "INSERT INTO ``Registry`` ($columns) VALUES ($values)" | Out-Null
}
$exe = '"[INSTALLDIR]Prism.exe"'
foreach ($kind in @(@('prism', "URL:$Title"), @('Prism.AudioFile', $Title))) {
    Add-Reg $kind[0] $null $kind[1]
    Add-Reg "$($kind[0])\DefaultIcon" $null "$exe,0"
    Add-Reg "$($kind[0])\shell\open\command" $null "$exe `"%1`""
    Add-Reg $kind[0] '-' $null
}
Add-Reg 'prism' 'URL Protocol' $null
$audio = 'aac flac m4a mp3 ogg opus wav webm wma'
foreach ($type in $audio.Split(' ')) { Add-Reg ".$type\OpenWithProgids" 'Prism.AudioFile' $null }

# The file's own description, which Explorer shows: PID_SUBJECT.
$summary = Invoke-Com $db 'SummaryInformation' 'GetProperty' @(1)
Invoke-Com $summary 'Property' 'SetProperty' @(3, $Title) | Out-Null
Invoke-Com $summary 'Persist' 'InvokeMethod' $null | Out-Null
Invoke-Com $db 'Commit' 'InvokeMethod' $null | Out-Null
"name-msi: $Msi is `"$Title`""
