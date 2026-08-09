param(
    [string]$PhaseDuration = "30s",
    [int]$Vus = 20,
    [string]$KillNode = "kv-node3"
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

New-Item -ItemType Directory -Force -Path "$root\results" | Out-Null

function Wait-Healthy {
    param([int]$TimeoutSeconds = 120)
    $ports = 8081, 8082, 8083, 8084, 8085
    $elapsed = 0
    Write-Host "Waiting for all 5 nodes to report healthy (timeout ${TimeoutSeconds}s)..."
    while ($true) {
        $allUp = $true
        foreach ($p in $ports) {
            try {
                Invoke-RestMethod -Uri "http://localhost:$p/internal/health" -TimeoutSec 3 | Out-Null
            } catch {
                $allUp = $false
                break
            }
        }
        if ($allUp) { Write-Host "All nodes healthy."; return }
        if ($elapsed -ge $TimeoutSeconds) { throw "Timed out waiting for cluster to become healthy." }
        Start-Sleep -Seconds 2
        $elapsed += 2
    }
}

Write-Host "=== Building and starting 5-node cluster ==="
docker compose up -d --build
if ($LASTEXITCODE -ne 0) { throw "docker compose up failed" }

Wait-Healthy -TimeoutSeconds 120

# Discard a short warm-up run so the "before" phase isn't skewed by JVM
# cold-start (JIT compilation, connection pool ramp-up). Without this, the
# baseline phase looks artificially slow compared to later phases, which
# muddies the before/during/after comparison.
Write-Host "`n=== Warm-up (result discarded) ==="
$env:DURATION = "15s"
$env:VUS = "$Vus"
k6 run k6/load-test.js | Out-Null

$trendStats = "avg,min,med,max,p(90),p(95),p(99)"

Write-Host "`n=== Phase 1/3: baseline load (all 5 nodes healthy) ==="
$env:DURATION = $PhaseDuration
k6 run --summary-trend-stats=$trendStats --summary-export=results/before.json k6/load-test.js

Write-Host "`n=== Killing $KillNode to simulate a node failure ==="
docker stop $KillNode
Start-Sleep -Seconds 3

Write-Host "`n=== Phase 2/3: load with $KillNode down ==="
k6 run --summary-trend-stats=$trendStats --summary-export=results/during.json k6/load-test.js

Write-Host "`n=== Restarting $KillNode ==="
docker start $KillNode
Wait-Healthy -TimeoutSeconds 60
Start-Sleep -Seconds 3

Write-Host "`n=== Phase 3/3: load after recovery ==="
k6 run --summary-trend-stats=$trendStats --summary-export=results/after.json k6/load-test.js

Write-Host "`n=== Summary ==="
python scripts/summarize.py results/before.json results/during.json results/after.json | Tee-Object -FilePath results/summary.txt

Write-Host "`nFull k6 summaries are in results/before.json, results/during.json, results/after.json"