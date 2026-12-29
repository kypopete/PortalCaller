# Installs Portal Hub on a Meta Portal over USB. Double-click "Set up Portal.cmd" to start it.
# Works in the PowerShell that comes with Windows 10 and 11. Plain ASCII, so old consoles show it properly.
param(
    [string]$Adb,                # Use this adb instead of downloading one
    [string]$CatalogUrl = 'https://github.com/kypopete/PortalCaller/releases/latest/download/catalog.json',
    [string]$WorkFolder
)
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'   # The progress bar makes downloads many times slower
[Net.ServicePointManager]::SecurityProtocol = [Net.ServicePointManager]::SecurityProtocol -bor [Net.SecurityProtocolType]::Tls12

$HubPackage = 'com.kypopete.portalhub'
$InstallerOverlay = 'com.facebook.aloha.rro.niu.android'
if (-not $WorkFolder) { $WorkFolder = Join-Path $env:LOCALAPPDATA 'PortalHub' }
New-Item -ItemType Directory -Force $WorkFolder | Out-Null

function Title($number, $text) { Write-Host ''; Write-Host "  $number of 5  " -ForegroundColor Black -BackgroundColor Yellow -NoNewline; Write-Host "  $text" -ForegroundColor White; Write-Host '' }
function Say($text)  { Write-Host "    $text" -ForegroundColor Gray }
function Good($text) { Write-Host "    OK  $text" -ForegroundColor Green }
function Warn($text) { Write-Host "    !   $text" -ForegroundColor Yellow }
function Ask($question, $default) {
    if ($default) { $hint = 'Y/n' } else { $hint = 'y/N' }
    $answer = (Read-Host "    $question [$hint]").Trim()
    if ($answer -eq '') { return $default }
    return $answer -match '^[Yy]'
}

function Invoke-Adb {
    # adb writes ordinary messages to its error stream, which must not stop the script.
    $ErrorActionPreference = 'Continue'
    $all = @()
    if ($script:Serial) { $all += @('-s', $script:Serial) }
    $output = & $script:Adb @all @args 2>&1 | ForEach-Object { "$_" }
    $script:AdbWorked = ($LASTEXITCODE -eq 0)
    return ($output -join "`n").Trim()
}
function Get-Prop($name) { return Invoke-Adb shell getprop $name }

function Save-File($url, $path) {
    try { Invoke-WebRequest -UseBasicParsing -Uri $url -OutFile $path }
    catch { throw "Couldn't download $url`n    $($_.Exception.Message)" }
}

function Get-PlatformTools {
    if ($script:Adb) { return }
    $found = Get-Command adb -ErrorAction SilentlyContinue
    if ($found) { $script:Adb = $found.Source; return }
    $script:Adb = Join-Path $WorkFolder 'platform-tools\adb.exe'
    if (Test-Path $script:Adb) { return }
    Say "Downloading Google's Android tools (about 7 MB)..."
    $zip = Join-Path $WorkFolder 'platform-tools.zip'
    Save-File 'https://dl.google.com/android/repository/platform-tools-latest-windows.zip' $zip
    Expand-Archive -Force $zip $WorkFolder
    Remove-Item $zip
}

function Wait-Portal {
    $shown = ''
    while ($true) {
        $script:Serial = $null
        $lines = @((Invoke-Adb devices -l) -split "`n" | Where-Object { $_ -match '^(\S+)\s+(device|unauthorized|offline|no permissions)' })
        $ready = @($lines | Where-Object { $_ -match '^\S+\s+device\b' })
        if ($ready.Count -eq 1) { $script:Serial = ($ready[0] -split '\s+')[0]; return }
        if ($ready.Count -gt 1) {
            for ($i = 0; $i -lt $ready.Count; $i++) { Say "$($i + 1).  $($ready[$i])" }
            $pick = 0
            [void][int]::TryParse((Read-Host '    Which one is the Portal? Type its number'), [ref]$pick)
            if ($pick -ge 1 -and $pick -le $ready.Count) { $script:Serial = ($ready[$pick - 1] -split '\s+')[0]; return }
            continue
        }
        if ($lines -match 'unauthorized') { $now = 'Found it. Now choose Allow on the Portal screen (tick "Always allow" too).' }
        else { $now = 'Waiting for the Portal... If nothing happens, try another USB-C cable. Some only charge.' }
        if ($now -ne $shown) { Say $now; $shown = $now }
        Start-Sleep -Seconds 2
    }
}

function Install-Apk($path, $name) {
    $result = Invoke-Adb install -r $path
    if ($script:AdbWorked -and $result -match 'Success') { Good "$name is installed"; return $true }
    if ($result -match 'UPDATE_INCOMPATIBLE') {
        Warn "$name is already there, but signed with a different key. Uninstall it on the Portal, then run this again."
    } elseif ($result -match 'INSUFFICIENT_STORAGE') { Warn 'The Portal is out of space.' }
    else { Warn "Android refused to install ${name}:"; Say $result }
    return $false
}

function Install-Aurora {
    # The version number comes from F-Droid, which builds and signs this copy.
    $about = Invoke-RestMethod -UseBasicParsing 'https://f-droid.org/api/v1/packages/com.aurora.store'
    $apk = Join-Path $WorkFolder 'aurora.apk'
    Save-File "https://f-droid.org/repo/com.aurora.store_$($about.suggestedVersionCode).apk" $apk
    if (Install-Apk $apk 'Aurora Store') {
        [void](Invoke-Adb shell appops set com.aurora.store REQUEST_INSTALL_PACKAGES allow)
        Say 'Open it from the Portal home screen. Choose the Anonymous sign-in, not your own Google account.'
    }
    Remove-Item $apk -ErrorAction SilentlyContinue
}

try {
    Write-Host ''
    Write-Host '    PORTAL HUB SETUP' -ForegroundColor Yellow
    Say 'This puts Portal Hub on your Portal. After this, games and apps arrive over Wi-Fi.'

    Title 1 'Get the tools ready'
    Get-PlatformTools
    Good 'Android tools are ready'

    Title 2 'Connect the Portal'
    Say 'On the Portal:   Settings > Debug > turn on ADB Enabled'
    Say 'Then plug a USB-C cable from the Portal into this PC. Keep the Portal on its own power.'
    Write-Host ''
    Wait-Portal
    $model = Get-Prop ro.product.model
    $maker = Get-Prop ro.product.manufacturer
    $code = Get-Prop ro.product.device
    $api = 0
    [void][int]::TryParse((Get-Prop ro.build.version.sdk), [ref]$api)
    Good "Connected to $maker $model ($code), Android API $api"
    if ($api -lt 28) { throw 'Portal Hub needs Android 9 or newer.' }
    $known = 'aloha', 'ripley', 'terry', 'omni', 'cipher', 'atlas'
    if ("$maker" -notmatch 'Facebook|Meta' -and $known -notcontains $code) {
        if (-not (Ask "This doesn't look like a Portal. Install on it anyway?" $false)) { throw 'Stopped. Nothing was changed.' }
    }

    Title 3 'Install Portal Hub'
    try { $catalog = Invoke-RestMethod -UseBasicParsing $CatalogUrl }
    catch { throw "There's no release of Portal Hub yet, or this PC is offline. See the README's First-time setup.`n    $($_.Exception.Message)" }
    if ($catalog -is [string]) { $catalog = $catalog | ConvertFrom-Json }
    $hub = $catalog.items | Where-Object { $_.type -eq 'hub' } | Select-Object -First 1
    if (-not $hub) { throw 'The app list has no Portal Hub in it.' }
    Say "Downloading version $($hub.versionName)..."
    $apk = Join-Path $WorkFolder 'portal-hub.apk'
    Save-File ($catalog.base + $hub.file) $apk
    if ((Get-FileHash $apk -Algorithm SHA256).Hash -ne $hub.sha256) { throw 'The download was damaged. Run this again.' }
    if (-not (Install-Apk $apk 'Portal Hub')) { throw "Portal Hub wasn't installed." }

    Title 4 'Let it install your apps'
    [void](Invoke-Adb shell appops set $HubPackage REQUEST_INSTALL_PACKAGES allow)
    if ((Invoke-Adb shell appops get $HubPackage REQUEST_INSTALL_PACKAGES) -match 'allow') { Good 'Portal Hub can install and update apps' }
    else { Warn "Couldn't give permission. Games will work, but apps like PortCall won't install from the hub." }

    if ((Invoke-Adb shell cmd overlay list) -match "\[x\]\s+$([regex]::Escape($InstallerOverlay))") {
        Write-Host ''
        Say "On some Portals, a Meta colour theme makes Android's Install button invisible."
        Say "Turning that theme off fixes it. To undo it later:  adb shell cmd overlay enable $InstallerOverlay"
        if (Ask 'Turn it off?' $true) {
            [void](Invoke-Adb shell cmd overlay disable $InstallerOverlay)
            if ($script:AdbWorked) { Good 'Install buttons will be readable' } else { Warn "Couldn't change it. Installs may show a blank box." }
        }
    }

    Title 5 'Extras'
    Say 'Aurora Store is an unofficial way to get apps from Google Play. It sits beside Portal Hub.'
    Say "It isn't made by Google and goes against Google Play's terms. Many apps won't suit a TV remote."
    if (Ask 'Add Aurora Store?' $false) {
        try { Install-Aurora } catch { Warn "Aurora Store wasn't added: $($_.Exception.Message)" }
    } else { Say 'Skipped. Run this again if you change your mind.' }

    [void](Invoke-Adb shell am start -n "$HubPackage/.HomeActivity")
    Write-Host ''
    Write-Host '    ALL DONE' -ForegroundColor Green
    Say 'Portal Hub is open on your Portal. You can unplug the cable.'
} catch {
    Write-Host ''
    Write-Host "    STOPPED: $($_.Exception.Message)" -ForegroundColor Red
    exit 1
}
