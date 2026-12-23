# Read-only hardware check for AI COMMAND CENTER.
# Installs nothing, changes nothing, sends nothing. Prints no user or computer name.
& {
  $ErrorActionPreference = 'SilentlyContinue'
  $os  = Get-CimInstance Win32_OperatingSystem
  $cpu = Get-CimInstance Win32_Processor | Select-Object -First 1
  "OS:   $($os.Caption) build $($os.BuildNumber) $($os.OSArchitecture)"
  "CPU:  $($cpu.Name) | cores $($cpu.NumberOfCores) | threads $($cpu.NumberOfLogicalProcessors)"
  "RAM:  total {0:N1} GB | free {1:N1} GB" -f ($os.TotalVisibleMemorySize/1MB), ($os.FreePhysicalMemory/1MB)
  # Win32_VideoController reports at most 4 GB of VRAM, so read the driver's 64-bit value.
  $key = 'HKLM:\SYSTEM\CurrentControlSet\Control\Class\{4d36e968-e325-11ce-bfc1-08002be10318}\0*'
  $gpus = @(Get-ItemProperty $key | Where-Object { $_.DriverDesc })
  if ($gpus.Count -eq 0) { "GPU:  not detected" }
  foreach ($g in $gpus) {
    $mem = $g.'HardwareInformation.qwMemorySize'
    $size = if ($mem) { "{0:N1} GB" -f ($mem/1GB) } else { "unknown" }
    "GPU:  $($g.DriverDesc) | VRAM $size | driver $($g.DriverVersion)"
  }
  foreach ($d in @(Get-CimInstance Win32_LogicalDisk -Filter 'DriveType=3')) {
    "DISK: $($d.DeviceID) free {0:N0} GB of {1:N0} GB" -f ($d.FreeSpace/1GB), ($d.Size/1GB)
  }
  foreach ($t in 'ollama','python','node','git','docker','wsl') {
    $found = if (Get-Command $t) { 'yes' } else { 'no' }
    "TOOL: $t = $found"
  }
}
