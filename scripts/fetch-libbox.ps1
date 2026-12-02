# Downloads the pinned sing-box-lx libbox AAR (AmneziaWG 1.x/2.0/3.x).
# Built from Leadaxe/sing-box-lx v1.14.4-lx.37 with `with_clash_api` so the app can read
# per-tunnel traffic and latency from the local Clash API.
# The AAR is intentionally not stored in git (it is ~120 MB).
$ErrorActionPreference = "Stop"

$Version = "1.14.4-lx.37"
$Sha256 = "66ce858975ca2273f6be4f8629b1c5388d061cb813ffed2873808d862052e0b0"
$Url = "https://github.com/Skeltx/Amnezia-MT/releases/download/libbox-$Version-clash/libbox.aar"

$Root = Split-Path -Parent $PSScriptRoot
$Dest = Join-Path $Root "ui\libs\libbox.aar"
New-Item -ItemType Directory -Force -Path (Split-Path -Parent $Dest) | Out-Null

if (Test-Path $Dest) {
    $hash = (Get-FileHash $Dest -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($hash -eq $Sha256) {
        Write-Host "libbox $Version already present"
        exit 0
    }
}

Write-Host "Downloading libbox $Version..."
$tmp = "$Dest.tmp"
curl.exe -L --retry 3 --fail -o $tmp $Url
$hash = (Get-FileHash $tmp -Algorithm SHA256).Hash.ToLowerInvariant()
if ($hash -ne $Sha256) {
    Remove-Item $tmp -Force
    throw "libbox checksum mismatch: $hash"
}
Move-Item $tmp $Dest -Force
Write-Host "libbox $Version ready at $Dest"
