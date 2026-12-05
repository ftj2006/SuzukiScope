<#
.SYNOPSIS
Relays an ELM327 Bluetooth serial port (COMx) to TCP on 127.0.0.1, so the probe CLI running in
WSL can reach the adapter. It only copies bytes; it sends nothing to the car by itself.

.DESCRIPTION
WSL cannot open Windows COM ports. With WSL's mirrored networking, the probe connects to this
bridge at 127.0.0.1:<TcpPort>. The COM port is opened once at start (this is when Windows makes
the Bluetooth connection) and stays open across probe runs.

.EXAMPLE
powershell -ExecutionPolicy Bypass -File tools\probe\bridge\com-tcp-bridge.ps1 -ComPort COM5
#>
param(
    [Parameter(Mandatory = $true)][string]$ComPort,
    [int]$Baud = 115200,
    [int]$TcpPort = 35000
)

$ErrorActionPreference = 'Stop'

$serial = New-Object System.IO.Ports.SerialPort $ComPort, $Baud, ([System.IO.Ports.Parity]::None), 8, ([System.IO.Ports.StopBits]::One)
$serial.ReadTimeout = 50
$serial.WriteTimeout = 2000
Write-Host "Opening $ComPort (Bluetooth connects now, this can take a few seconds)..."
$serial.Open()
Write-Host "$ComPort open."

$listener = New-Object System.Net.Sockets.TcpListener ([System.Net.IPAddress]::Loopback), $TcpPort
$listener.Start()
Write-Host "Listening on 127.0.0.1:$TcpPort. Run the probe in WSL. Ctrl+C to stop."

$buffer = New-Object byte[] 4096
try {
    while ($true) {
        $client = $listener.AcceptTcpClient()
        $client.NoDelay = $true
        $socket = $client.Client
        $net = $client.GetStream()
        $serial.DiscardInBuffer()
        Write-Host "$(Get-Date -Format T) probe connected"
        try {
            while ($true) {
                $idle = $true
                if ($net.DataAvailable) {
                    $count = $net.Read($buffer, 0, $buffer.Length)
                    if ($count -le 0) { break }
                    $serial.Write($buffer, 0, $count)
                    $idle = $false
                }
                $waiting = $serial.BytesToRead
                if ($waiting -gt 0) {
                    $count = $serial.Read($buffer, 0, [Math]::Min($waiting, $buffer.Length))
                    $net.Write($buffer, 0, $count)
                    $idle = $false
                }
                if ($idle) {
                    # A readable socket with nothing to read means the probe closed the connection.
                    if ($socket.Poll(0, [System.Net.Sockets.SelectMode]::SelectRead) -and $socket.Available -eq 0) { break }
                    [System.Threading.Thread]::Sleep(1)
                }
            }
        } catch {
            Write-Host "Connection error: $($_.Exception.Message)"
        } finally {
            $client.Close()
            Write-Host "$(Get-Date -Format T) probe disconnected ($ComPort stays open)"
        }
    }
} finally {
    $listener.Stop()
    if ($serial.IsOpen) { $serial.Close() }
    Write-Host "Bridge stopped; $ComPort closed."
}
