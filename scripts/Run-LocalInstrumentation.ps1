param(
    [string]$Adb = 'C:\AndroidStudio\platform-tools\adb.exe',
    [string]$DeviceSerial
)

$ErrorActionPreference = 'Stop'
[string[]]$deviceArgs = if ($DeviceSerial) { '-s', $DeviceSerial } else { '-e' }
$app = 'com.livesignalmap.mobile.localtests'
$testApp = "$app.test"
$runner = "$testApp/androidx.test.runner.AndroidJUnitRunner"
$namespace = 'com.livesignalmap.mobile'

# Список содержит только локальные проверки. Методы E2E не добавляются автоматически.
$groups = [ordered]@{
    'ExampleInstrumentedTest' = @('useAppContext')
    'data.local.MeasurementMigrationTest' = @(
        'keepsV1RowsAndStatusesButExcludesUnverifiedRowsFromPendingQueue',
        'opensInstalledV2AndExcludesItsPendingRowsFromQueue',
        'preservesVerifiedV3QueueAndInitializesDeliveryFields'
    )
    'data.local.MeasurementDaoTest' = @(
        'insertAndReadMeasurement',
        'updateMeasurementSyncStatus',
        'getPendingReturnsOnlyPendingMeasurements'
    )
    'data.sync.MeasurementQueueIsolationTest' = @(
        'excludedMeasurementsNeverReachHttpOrConsumeAttempts',
        'drainSendsPendingAndRetriesFailedOnlyAfterExplicitRequeue',
        'reservedAttemptSurvivesReopeningRoomWithoutARefund'
    )
    'data.sync.MeasurementSyncWorkTest' = @(
        'signalFromNewMeasurementWhileWorkerIsFinishingRunsInTheSameUniqueQueue'
    )
    'ui.screens.AuditoriumNavigationTest' = @(
        'selectingAThenBUpdatesMeasurementThroughBottomNavigationAndPanel',
        'selectedRoomWithoutServerMappingRemainsVisibleThroughBothRoutes'
    )
    'data.network.AndroidNetworkMonitorTest' = @(
        'createsMonitorAndPublishesInitialState',
        'returnsConsistentCurrentNetworkState',
        'closePublishesUnknownState',
        'repeatedCloseDoesNotChangeState',
        'synchronousSnapshotRemainsAvailableAfterClose'
    )
}

function Invoke-AdbCommand([string]$Step, [string[]]$CommandArguments) {
    # В PowerShell 5.1 stderr нативной команды может быть представлен объектами ErrorRecord.
    $ErrorActionPreference = 'Continue'
    $global:LASTEXITCODE = $null
    $result = & $Adb @deviceArgs @CommandArguments 2>&1
    $exitCode = $global:LASTEXITCODE
    if ($null -eq $exitCode) {
        throw "ADB could not start during ${Step}: $($result -join [Environment]::NewLine)"
    }
    if ($exitCode -ne 0) {
        $details = $result -join [Environment]::NewLine
        throw "ADB failed during $Step (exit code ${exitCode}): $details"
    }
    $result | ForEach-Object { [string]$_ }
}

$null = Get-Command -Name $Adb -ErrorAction Stop
foreach ($package in @($app, $testApp)) {
    $installed = Invoke-AdbCommand -Step "checking package $package" -CommandArguments @(
        'shell', 'pm', 'list', 'packages', $package
    )
    if ($installed -notcontains "package:$package") {
        throw "Package $package is not installed. Install the isolated localtests APK pair."
    }
}

$instrumentation = Invoke-AdbCommand -Step 'checking the instrumentation runner' -CommandArguments @(
    'shell', 'pm', 'list', 'instrumentation', $app
)
if (-not ($instrumentation -match "^instrumentation:$([regex]::Escape($runner))\s+\(target=$([regex]::Escape($app))\)\s*$")) {
    throw "Both packages are installed, but runner $runner is not registered for $app."
}

$total = 0
foreach ($group in $groups.GetEnumerator()) {
    $class = "$namespace.$($group.Key)"
    $selectors = ($group.Value | ForEach-Object { "${class}#$_" }) -join ','
    Write-Host ''
    Write-Host "$class ($($group.Value.Count))"

    # Для каждого класса создаём новый процесс только изолированного приложения.
    Invoke-AdbCommand -Step "stopping the isolated process before $class" -CommandArguments @(
        'shell', 'am', 'force-stop', $app
    )
    $output = @(Invoke-AdbCommand -Step "running $class" -CommandArguments @(
        'shell', 'am', 'instrument', '-w', '-e', 'class', $selectors, $runner
    ))
    $output | ForEach-Object { Write-Host $_ }
    $expected = '^\s*OK \(' + $group.Value.Count + ' tests?\)\s*$'
    if (-not ($output -match $expected) -or
        ($output -join [Environment]::NewLine) -match 'InvalidTestClassError|FAILURES!!!|INSTRUMENTATION_FAILED|Process crashed') {
        throw "$class did not succeed. Remaining groups were not run."
    }
    $total += $group.Value.Count
}

Write-Host "Local instrumentation succeeded: $total tests in $($groups.Count) groups."
