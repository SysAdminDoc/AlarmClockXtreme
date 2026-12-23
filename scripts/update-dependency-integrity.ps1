$ErrorActionPreference = "Stop"

$repoRoot = Split-Path -Parent $PSScriptRoot
Push-Location $repoRoot
try {
    # The release graphs, then every task CI runs.
    & .\gradlew.bat resolveDependencyIntegrity `
        :app:verifyLocalizedPrimaryScreens `
        :app:lintFdroidDebug `
        :app:verifyFdroidCiReleaseSize `
        :app:lintVitalAnalyzePlayRelease `
        :app:lintVitalAnalyzeFdroidRelease `
        :wear:lintVitalAnalyzeRelease `
        :app:testPlayDebugUnitTest `
        :app:testFdroidDebugUnitTest `
        :wear:testDebugUnitTest `
        --write-locks `
        --write-verification-metadata sha256 `
        --no-daemon `
        --console=plain
    if ($LASTEXITCODE -ne 0) {
        throw "Gradle dependency-integrity refresh failed with exit code $LASTEXITCODE."
    }
    Write-Host "Dependency metadata refreshed. Review verification-metadata.xml and both lockfiles before committing."
    Write-Host "This only sees what Windows downloads. After pushing, start the 'Dependency checksums' workflow and merge the Linux entries it uploads."
} finally {
    Pop-Location
}
