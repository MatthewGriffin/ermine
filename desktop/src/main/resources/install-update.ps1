# Installs an update once Stoatmeal has closed, then opens it again.
# It gets everything from the environment, so that no path needs quoting.
Wait-Process -Id $env:ERMINE_PID -Timeout 60 -ErrorAction SilentlyContinue
Start-Process msiexec.exe -ArgumentList "/i `"$env:ERMINE_MSI`" /passive /norestart" -Wait
Start-Process $env:ERMINE_EXE
