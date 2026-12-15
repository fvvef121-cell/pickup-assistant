# PowerShell 7. Inspect this checkout's unsigned release or signed debug APK.
param([switch]$Release, [string]$Sdk = $env:ANDROID_HOME, [string]$BuildTools = '36.0.0')
$ErrorActionPreference = 'Stop'
if (!$Sdk) { throw 'Set ANDROID_HOME or pass -Sdk with the Android SDK directory.' }
$tools = Join-Path $Sdk "build-tools/$BuildTools"
$variant = if ($Release) { 'release' } else { 'debug' }
$fileName = if ($Release) { 'app-release-unsigned.apk' } else { 'app-debug.apk' }
$apk = Join-Path $PSScriptRoot "app/build/outputs/apk/$variant/$fileName"
if (!(Test-Path -LiteralPath $apk -PathType Leaf)) { throw "Build $variant first." }
if (!$Release) {
    & "$tools\apksigner.bat" verify --verbose $apk
    if ($LASTEXITCODE -ne 0) { throw 'Debug APK signature verification failed' }
} else {
    Write-Output 'Inspecting unsigned Release APK. No signing identity is verified.'
}
$badging = & "$tools\aapt2.exe" dump badging $apk
if ($LASTEXITCODE -ne 0) { throw 'Cannot inspect APK' }
$badging | Select-String "^(package:|minSdkVersion:|targetSdkVersion:|launchable-activity:|uses-permission)"
foreach ($expected in @("package: name='local.pickup.assistant'", "versionCode='8' versionName='1.0.0'", "minSdkVersion:'26'", "targetSdkVersion:'37'", "launchable-activity: name='local.pickup.assistant.MainActivity'")) {
    if (-not ($badging -match [regex]::Escape($expected))) { throw "Missing $expected" }
}
if ($Release) {
    if ($badging -match '^application-debuggable') { throw 'Release APK is debuggable' }
    & "$tools\zipalign.exe" -c -P 16 4 $apk
    if ($LASTEXITCODE -ne 0) { throw 'APK alignment failed' }
}
$custom = 'local.pickup.assistant.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION'
$expectedPermissions = @($custom, 'android.permission.READ_SMS', 'android.permission.RECEIVE_SMS')
$permissions = foreach ($line in $badging) {
    if ($line -match '^uses-permission') {
        if ($line -notmatch "name='([^']+)'") { throw "Unknown permission $line" }
        $Matches[1]
    }
}
if (Compare-Object $expectedPermissions @($permissions) -CaseSensitive) {
    throw 'APK permissions do not match the release allowlist'
}
$merged = Join-Path $PSScriptRoot "app\build\intermediates\merged_manifests\$variant"
$file = Get-ChildItem $merged -Filter AndroidManifest.xml -Recurse -File
if (@($file).Count -ne 1) { throw 'Expected one merged manifest' }
[xml]$manifest = Get-Content $file.FullName -Raw -Encoding UTF8
$ns = 'http://schemas.android.com/apk/res/android'
$mergedPermissions = foreach ($node in $manifest.SelectNodes('/manifest/*[starts-with(local-name(), "uses-permission")]')) {
    $node.GetAttribute('name', $ns)
}
if (Compare-Object $expectedPermissions @($mergedPermissions) -CaseSensitive) {
    throw 'Merged permissions do not match the release allowlist'
}
$app = $manifest.manifest.application
if ($Release -and ($app.debuggable -eq 'true' -or $app.testOnly -eq 'true' -or
    $app.usesCleartextTraffic -ne 'false')) { throw 'Unexpected release application flags' }
$share = $manifest.SelectSingleNode('/manifest/application/activity/intent-filter[action/@*[local-name()="name" and .="android.intent.action.SEND"] and data/@*[local-name()="mimeType" and .="text/plain"]]')
if ($null -eq $share) { throw 'Missing text sharing entry point' }
$sms = $app.receiver | Where-Object name -eq 'local.pickup.assistant.SmsReceiver'
$listener = $app.service | Where-Object name -eq 'local.pickup.assistant.SmsNotifications'
if ($sms.permission -ne 'android.permission.BROADCAST_SMS' -or $sms.exported -ne 'true' -or
    $sms.'intent-filter'.action.name -ne 'android.provider.Telephony.SMS_RECEIVED' -or
    $listener.permission -ne 'android.permission.BIND_NOTIFICATION_LISTENER_SERVICE' -or
    $listener.exported -ne 'false' -or
    $listener.'intent-filter'.action.name -ne 'android.service.notification.NotificationListenerService') {
    throw 'Invalid receiver or listener security settings'
}
if ($app.allowBackup -ne 'false' -or $app.fullBackupContent -ne '@xml/backup_rules' -or
    $app.dataExtractionRules -ne '@xml/data_extraction_rules') { throw 'Incorrect backup settings' }
$tree = & "$tools\aapt2.exe" dump xmltree $apk --file AndroidManifest.xml
if ($LASTEXITCODE -ne 0 -or -not ($tree -match 'allowBackup.*=(false|0x0)$') -or
    -not ($tree -match 'dataExtractionRules') -or -not ($tree -match 'fullBackupContent')) {
    throw 'APK backup policy missing'
}
if ($Release -and (($tree -match '(debuggable|testOnly).*=(true|0xffffffff)$') -or
    -not ($tree -match 'usesCleartextTraffic.*=(false|0x0)$'))) { throw 'Insecure package flags' }
$resources = (& "$tools\aapt2.exe" dump resources $apk) -join [Environment]::NewLine
if ($LASTEXITCODE -ne 0) { throw 'Could not inspect APK resource table' }
$paths = @{}
foreach ($resource in @('xml/backup_rules','xml/data_extraction_rules','raw/pickup_rules')) {
    $m = [regex]::Match($resources, ('resource (0x[0-9a-fA-F]+) ' + $resource + '\s+\(\) \(file\) (res/\S+)'))
    if (!$m.Success) { throw "Cannot locate $resource" }
    $paths[$resource] = $m.Groups[2].Value
    if ($resource.StartsWith('xml/')) {
        $attr = if ($resource -eq 'xml/backup_rules') { 'fullBackupContent' } else { 'dataExtractionRules' }
        if (-not ($tree -match ($attr + '.*=@' + $m.Groups[1].Value))) { throw 'Backup reference mismatch' }
    }
}
foreach ($name in @('backup_rules','data_extraction_rules')) {
    $xml = & "$tools\aapt2.exe" dump xmltree $apk --file $paths["xml/$name"]
    if ($LASTEXITCODE -ne 0) { throw "APK missing $name" }
    $sections = if ($name -eq 'backup_rules') { @('full-backup-content') } else {
        @('cloud-backup','device-transfer','cross-platform-transfer')
    }
    $dump = $xml -join [Environment]::NewLine
    foreach ($section in $sections) {
        $part = [regex]::Split($dump, "(?m)^\s*E: $section\b")
        if ($part.Count -ne 2) { throw "Missing section $section" }
        $body = ($part[1] -split '(?m)^\s*E: (?:cloud-backup|device-transfer|cross-platform-transfer)\b')[0]
        foreach ($domain in @('root','file','database','sharedpref','external','device_root','device_file','device_database','device_sharedpref')) {
            if (-not $body.Contains('domain="' + $domain + '"')) { throw "Missing $domain in $section" }
        }
        if ([regex]::Matches($body, 'E: exclude\b').Count -ne 9 -or
            [regex]::Matches($body, 'path="\."').Count -ne 9) { throw "Invalid exclusions in $section" }
    }
}
# Compare with synthetic fixtures in memory. Never print messages or identifiers.
$samples = @(Get-Content -Encoding utf8 -LiteralPath (Join-Path $PSScriptRoot 'fixtures\stage3.txt'))
if ($samples.Count -ne 4) { throw 'Expected four local SMS fixtures' }
$samples += (Get-Content -Encoding utf8 -LiteralPath (Join-Path $PSScriptRoot 'fixtures\stage5.txt'))
if ($samples.Count -ne 5) { throw 'Missing shelf regression fixture' }
$samples += @([regex]::Matches(($samples -join " "), '[A-Za-z0-9]+-\d+-\d+') | ForEach-Object { $_.Value })
$food = @(Get-Content -Encoding utf8 -LiteralPath (Join-Path $PSScriptRoot 'fixtures\stage6.txt'))
if ($food.Count -ne 2) { throw 'Missing food regression samples' }
$samples += $food
$zip = [IO.Compression.ZipFile]::OpenRead($apk)
try {
    $sawRoom = $false
    $sawRules = $false
    $sawTemplates = $false
    $sawEditor = $false
    $sawBlocks = $false
    $sawOriginal = $false
    foreach ($entry in $zip.Entries) {
        if ($entry.FullName -match '\.(jks|keystore|p12|pfx|dpapi|lineage)$') { throw 'Signing file packaged' }
        if ($entry.FullName -match '(^|/)(fixtures|private|samples|stage[356]\.txt|expected\.json|ParserTest\.class)(/|$)') {
            throw 'Test file found in APK'
        }
        if ($entry.FullName -eq $paths['raw/pickup_rules']) { $sawRules = $true }
        if ($entry.Length -eq 0) { continue }
        $stream = $entry.Open()
        try {
            $bytes = [IO.MemoryStream]::new()
            $stream.CopyTo($bytes)
            $buffer = $bytes.ToArray()
            $bytes.Dispose()
            $utf8 = [Text.Encoding]::UTF8.GetString($buffer)
            $utf16 = [Text.Encoding]::Unicode.GetString($buffer)
            if ($entry.Name -match '^classes.*\.dex$') {
                if ($utf8.Contains('TemplateDao_Impl')) { $sawTemplates = $true }
                if ($utf8.Contains('BlockDao_Impl')) { $sawBlocks = $true }
                if ($utf8.Contains('OriginalKt')) { $sawOriginal = $true }
                if ($utf8.Contains('RuleEditorKt')) { $sawEditor = $true }
                if ($utf8.Contains('PickupDatabase_Impl')) { $sawRoom = $true }
            }
            if ($entry.Name -match '^classes.*\.dex$' -and $utf8.Contains('org/robolectric/')) { throw 'Test runtime in APK' }
            foreach ($sample in $samples) {
                if ($utf8.Contains($sample) -or $utf16.Contains($sample)) {
                    throw 'A synthetic SMS fixture was packaged'
                }
            }
        } finally { $stream.Dispose() }
    }
    if (!$sawBlocks -or !$sawOriginal) { throw 'Missing block rules or original SMS lookup' }
    if (!$sawTemplates -or !$sawEditor) { throw 'Missing template storage or editor' }
    if (!$sawRoom) { throw 'Missing Room generated database' }
    if (!$sawRules) { throw 'Missing built-in rule resource' }
} finally { $zip.Dispose() }
'PASS: entry point, permissions, backup exclusions, Room, custom templates, blocks, original SMS lookup, plain text sharing, rule resource, synthetic fixture scan'
Get-FileHash -Algorithm SHA256 $apk | Format-List
