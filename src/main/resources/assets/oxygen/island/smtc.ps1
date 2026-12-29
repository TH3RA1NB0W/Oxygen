param([string]$ArtOut = '')
$ErrorActionPreference = 'Stop'

# Capability probe: the SMTC WinRT types exist on Windows 10 1809+ only. Exit code 2 tells the host
# that this Windows cannot run SMTC so polling stops instead of respawning this script forever.
try {
    Add-Type -AssemblyName System.Runtime.WindowsRuntime
    $null = [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager, Windows.Media.Control, ContentType=WindowsRuntime]
} catch {
    exit 2
}

try {
    $asTaskGeneric = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
        $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1'
    })[0]
    function Await-WinRt($operation, $resultType) {
        $method = $asTaskGeneric.MakeGenericMethod($resultType)
        $task = $method.Invoke($null, @($operation))
        $task.Wait(2500) | Out-Null
        if ($task.IsCompleted) { return $task.Result }
        return $null
    }
    $managerType = [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager, Windows.Media.Control, ContentType=WindowsRuntime]
    $propsType = [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionMediaProperties, Windows.Media.Control, ContentType=WindowsRuntime]

    $manager = Await-WinRt ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager, Windows.Media.Control, ContentType=WindowsRuntime]::RequestAsync()) $managerType
    if ($null -eq $manager) { exit 0 }
    $session = $manager.GetCurrentSession()
    if ($null -eq $session) { exit 0 }
    $playback = $session.GetPlaybackInfo()
    if ($null -eq $playback) { exit 0 }
    if ($playback.PlaybackStatus.ToString() -ne 'Playing') { exit 0 }
    $props = Await-WinRt ($session.TryGetMediaPropertiesAsync()) $propsType
    if ($null -eq $props) { exit 0 }

    $artPath = ''
    if (-not [string]::IsNullOrWhiteSpace($ArtOut)) {
        try {
            $thumbRef = $props.Thumbnail
            if ($null -ne $thumbRef) {
                $streamType = [Windows.Storage.Streams.IRandomAccessStreamWithContentType, Windows.Storage.Streams, ContentType=WindowsRuntime]
                $ras = Await-WinRt ($thumbRef.OpenReadAsync()) $streamType
                if ($null -ne $ras) {
                    # The awaited WinRT stream surfaces as a bare COM object in PowerShell 5.1, so the
                    # interface methods are invoked through reflection instead of direct member access.
                    $readIface = [Windows.Storage.Streams.IRandomAccessStream, Windows.Storage.Streams, ContentType=WindowsRuntime]
                    $input = $readIface.GetMethod('GetInputStreamAt').Invoke($ras, @([uint64]0))
                    $asStream = [System.IO.WindowsRuntimeStreamExtensions].GetMethod(
                        'AsStreamForRead',
                        [type[]]@([Windows.Storage.Streams.IInputStream, Windows.Storage.Streams, ContentType=WindowsRuntime])
                    )
                    $net = $asStream.Invoke($null, @($input))
                    try {
                        $outFile = [System.IO.Path]::GetFullPath($ArtOut)
                        $fs = [System.IO.File]::Create($outFile)
                        try { $net.CopyTo($fs) } finally { $fs.Dispose() }
                        if ((New-Object System.IO.FileInfo($outFile)).Length -gt 0) { $artPath = $outFile }
                    } finally {
                        $net.Dispose()
                    }
                }
            }
        } catch {
            $artPath = ''
        }
    }

    $source = [string]$session.SourceAppUserModelId
    $title = [string]$props.Title
    if ([string]::IsNullOrWhiteSpace($title)) { $title = $source }
    if ([string]::IsNullOrWhiteSpace($title)) { exit 0 }
    $obj = @{
        title = $title
        artist = [string]$props.Artist
        album = [string]$props.AlbumTitle
        source = $source
        art = $artPath
    }
    $json = $obj | ConvertTo-Json -Compress
    $bytes = [System.Text.Encoding]::UTF8.GetBytes($json)
    [Console]::Out.WriteLine([Convert]::ToBase64String($bytes))
} catch {
    exit 1
}
