# Compila Nómada nativo (Kotlin + Media3) desde Windows con el Ubuntu de WSL.
#   .\android_kotlin\build.ps1
# El APK queda en dist_android\Nomada-nativo-<versión>.apk. El registro, en /opt/nomada-android/kotlin.log (WSL).

$repo = (Resolve-Path "$PSScriptRoot\..").Path
$wslRepo = "/mnt/" + $repo.Substring(0, 1).ToLower() + ($repo.Substring(2) -replace "\\", "/")
$sdk = "$env:LOCALAPPDATA\Android\Sdk"
$wslSdk = "/mnt/" + $sdk.Substring(0, 1).ToLower() + ($sdk.Substring(2) -replace "\\", "/")
$log = "/opt/nomada-android/kotlin.log"

# Se ejecuta una copia del script sin los finales de línea de Windows (CRLF), que bash no entiende
$cmd = "sed 's/\r$//' '$wslRepo/android_kotlin/build.sh' > /tmp/nomada-kt-build.sh && " +
       "REPO='$wslRepo' WIN_SDK='$wslSdk' bash /tmp/nomada-kt-build.sh > $log 2>&1; s=`$?; tail -5 $log; exit `$s"
wsl -d Ubuntu-24.04 -u builder -e bash -c $cmd
if ($LASTEXITCODE -ne 0) {
    Write-Host "Falló la compilación. Busca el error en el registro: wsl -d Ubuntu-24.04 -- less $log" -ForegroundColor Red
    exit $LASTEXITCODE
}
Get-ChildItem "$repo\dist_android\Nomada-nativo-*.apk" | Select-Object Name, @{n = "MB"; e = { [math]::Round($_.Length / 1MB, 1) } }
