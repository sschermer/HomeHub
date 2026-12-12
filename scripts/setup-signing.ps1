# Run on your own PC; do not share the password or keystore.
$ErrorActionPreference = 'Stop'
$repo = 'sschermer/HomeHub'
$folder = Join-Path $HOME 'HomeHub-signing'
$store = Join-Path $folder 'homehub.p12'
if (-not (Get-Command gh -ErrorAction SilentlyContinue)) { throw 'GitHub CLI (gh) installieren und gh auth login ausführen.' }
if (-not (Get-Command keytool -ErrorAction SilentlyContinue)) { throw 'JDK 17 installieren und keytool in PATH aufnehmen.' }
gh auth status
if ($LASTEXITCODE -ne 0) { throw 'Zuerst gh auth login ausführen.' }
$existing = gh secret list --repo $repo
if ($LASTEXITCODE -ne 0) { throw 'Secrets nicht abrufbar.' }
if ($existing -match '^HOMEHUB_KEYSTORE_(BASE64|PASSWORD)\s') { throw 'Signatur-Secrets existieren bereits. Nicht ersetzen; vorhandenen Schlüssel verwenden.' }
New-Item -ItemType Directory -Force -Path $folder | Out-Null
if (Test-Path $store) { throw "Keystore existiert bereits: $store. Nicht überschreiben. Secrets bei Bedarf manuell aus dieser Datei wiederherstellen." }
$secure = Read-Host 'Neues Keystore-Passwort (mind. 12 Zeichen, sicher aufbewahren)' -AsSecureString
$ptr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)
try {
    $env:HOMEHUB_SIGNING_PASSWORD = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($ptr)
    if ($env:HOMEHUB_SIGNING_PASSWORD.Length -lt 12) { throw 'Passwort zu kurz.' }
    keytool -genkeypair -storetype PKCS12 -keystore $store -alias homehub -keyalg RSA -keysize 3072 -validity 36500 -dname 'CN=HomeHub' -storepass:env HOMEHUB_SIGNING_PASSWORD
    if ($LASTEXITCODE -ne 0) { throw 'keytool fehlgeschlagen.' }
    [Convert]::ToBase64String([IO.File]::ReadAllBytes($store)) | gh secret set HOMEHUB_KEYSTORE_BASE64 --repo $repo
    if ($LASTEXITCODE -ne 0) { throw 'Keystore-Secret fehlgeschlagen.' }
    $env:HOMEHUB_SIGNING_PASSWORD | gh secret set HOMEHUB_KEYSTORE_PASSWORD --repo $repo
    if ($LASTEXITCODE -ne 0) { throw 'Passwort-Secret fehlgeschlagen. Bestehenden Keystore behalten.' }
    Write-Host "Signatur eingerichtet. Keystore separat sichern: $store"
} finally {
    Remove-Item Env:HOMEHUB_SIGNING_PASSWORD -ErrorAction SilentlyContinue
    [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($ptr)
}
