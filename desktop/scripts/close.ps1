# For the build server: closes the app's window as a viewer would, and says what is left.
$all = Get-Process Dutchman
$all | Format-Table Id, MainWindowTitle, MainWindowHandle | Out-String | Write-Output
$app = $all | Where-Object { $_.MainWindowTitle -eq "Dutchman" } | Select-Object -First 1
$null = $app.Handle # keeps the exit code readable
$null = $app.CloseMainWindow()
$gone = $app.WaitForExit(8000)
Write-Output "gone: $gone after $([int]($app.ExitTime - (Get-Date)).TotalMilliseconds) ms, code $($app.ExitCode)"
Start-Sleep 2
Get-Process Dutchman -ErrorAction SilentlyContinue | Format-Table Id, MainWindowTitle, MainWindowHandle, StartTime | Out-String | Write-Output
