# Makes the key that signs every release. Run it once. Android only accepts updates signed with the same key.
param([string]$Folder = [Environment]::GetFolderPath('MyDocuments'), [switch]$NoPrompt)
$ErrorActionPreference = 'Stop'
$file = Join-Path $Folder 'PortalCaller signing-key.p12'
$secretsPage = 'https://github.com/kypopete/PortalCaller/settings/secrets/actions'

if (Test-Path $file) {
    Write-Host "You already have a key: $file" -ForegroundColor Yellow
    Write-Host 'Keep using it. A new key would mean uninstalling everything from each Portal.'
    exit 1
}

$random = New-Object byte[] 24
$source = [Security.Cryptography.RandomNumberGenerator]::Create()
$source.GetBytes($random)
$password = [Convert]::ToBase64String($random) -replace '[+/=]', 'x'

$rsa = [Security.Cryptography.RSA]::Create(3072)
$request = New-Object Security.Cryptography.X509Certificates.CertificateRequest('CN=PortalCaller', $rsa, [Security.Cryptography.HashAlgorithmName]::SHA256, [Security.Cryptography.RSASignaturePadding]::Pkcs1)
$certificate = $request.CreateSelfSigned([DateTimeOffset]::UtcNow.AddDays(-1), [DateTimeOffset]::UtcNow.AddYears(40))
$bytes = $certificate.Export([Security.Cryptography.X509Certificates.X509ContentType]::Pfx, $password)
[IO.File]::WriteAllBytes($file, $bytes)

Write-Host ''
Write-Host "Key saved to $file" -ForegroundColor Green
Write-Host 'Keep a backup of that file and the password somewhere private, such as a password manager.'
if ($NoPrompt) { return $password }

Write-Host ''
Write-Host 'Now add two secrets on GitHub. The page is opening.' -ForegroundColor White
Start-Process $secretsPage
Set-Clipboard ([Convert]::ToBase64String($bytes))
Write-Host ''
Write-Host '1. New repository secret. Name: SIGNING_KEY       The value is on your clipboard: paste it and save.'
[void](Read-Host '   Press Enter when that is saved')
Set-Clipboard $password
Write-Host '2. New repository secret. Name: SIGNING_PASSWORD  The value is on your clipboard: paste it and save.'
Write-Host '   Save this one in your password manager too.' -ForegroundColor Yellow
[void](Read-Host '   Press Enter when both are done')
Set-Clipboard ' '
Write-Host ''
Write-Host 'Last step: on the Actions page, open the newest run and choose Re-run all jobs.' -ForegroundColor White
Start-Process 'https://github.com/kypopete/PortalCaller/actions'
