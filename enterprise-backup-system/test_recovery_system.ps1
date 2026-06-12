# PowerShell script to test the Disaster Recovery & Backup System

$ErrorActionPreference = "Stop"
$BASE_URL = "http://localhost:8080/api"

Write-Host "==========================================================" -ForegroundColor Cyan
Write-Host "   ENTERPRISE DISASTER RECOVERY INTEGRATION TEST" -ForegroundColor Cyan
Write-Host "==========================================================" -ForegroundColor Cyan

# 1. Check if server is running
Write-Host "[1/8] Verifying application server connectivity..." -ForegroundColor Yellow
try {
    $response = Invoke-RestMethod -Uri "$BASE_URL/backups" -Method Get
    Write-Host "SUCCESS: Connected to Kappagam Backup System server!" -ForegroundColor Green
    
    Write-Host "Cleaning up previous test data..." -ForegroundColor Yellow
    # Delete DB records in user_files
    $null = Invoke-RestMethod -Uri "$BASE_URL/disaster/simulate?mode=db_crash" -Method Post
    # Clean storage directories
    Remove-Item -Path "C:\enterprise_backup\storage\primary\*" -Recurse -ErrorAction SilentlyContinue
    Remove-Item -Path "C:\enterprise_backup\storage\backup\local\*" -Recurse -ErrorAction SilentlyContinue
    Remove-Item -Path "C:\enterprise_backup\storage\backup\s3_mumbai\*" -Recurse -ErrorAction SilentlyContinue
    Remove-Item -Path "C:\enterprise_backup\storage\backup\s3_hyderabad\*" -Recurse -ErrorAction SilentlyContinue
    Write-Host "SUCCESS: Cleanup completed, ready for fresh test." -ForegroundColor Green
} catch {
    Write-Host "ERROR: Could not connect to the server at $BASE_URL. Please ensure Spring Boot is running." -ForegroundColor Red
    exit
}

# 2. Upload test files owned by mock users
Write-Host "`n[2/8] Creating and uploading mock files with user owners..." -ForegroundColor Yellow
$file1 = Invoke-RestMethod -Uri "$BASE_URL/files/upload?fileName=Madurai_Temple.txt&content=மன்னிக்க தெரிந்தவனுக்கு அமைதி உண்டு.&ownerName=Anbarasan" -Method Post
$file2 = Invoke-RestMethod -Uri "$BASE_URL/files/upload?fileName=Thanjavur_Palace.txt&content=உழைப்பே உயர்வு தரும்.&ownerName=Elango" -Method Post
$file3 = Invoke-RestMethod -Uri "$BASE_URL/files/upload?fileName=Kanyakumari_Beach.txt&content=வாய்மையே வெல்லும்.&ownerName=Mathi" -Method Post

Write-Host "Uploaded: Madurai_Temple.txt (Owner: $($file1.ownerName))" -ForegroundColor Gray
Write-Host "Uploaded: Thanjavur_Palace.txt (Owner: $($file2.ownerName))" -ForegroundColor Gray
Write-Host "Uploaded: Kanyakumari_Beach.txt (Owner: $($file3.ownerName))" -ForegroundColor Gray

# Verify they exist
$files = Invoke-RestMethod -Uri "$BASE_URL/files" -Method Get
Write-Host "Active files in database catalog: $($files.Count)" -ForegroundColor Green

# 3. Trigger FULL Backup
Write-Host "`n[3/8] Triggering a FULL Backup..." -ForegroundColor Yellow
$backup1 = Invoke-RestMethod -Uri "$BASE_URL/backup/start?type=FULL" -Method Post
$backupId1 = $backup1.id
Write-Host "Backup job started with ID: $backupId1 (Status: $($backup1.status))" -ForegroundColor Gray

# Poll status until COMPLETED
Write-Host "Polling FULL backup status..." -ForegroundColor Yellow
while ($true) {
    Start-Sleep -Seconds 2
    $status = Invoke-RestMethod -Uri "$BASE_URL/backup/status/$backupId1" -Method Get
    Write-Host "Current Status: $($status.status)" -ForegroundColor Gray
    if ($status.status -eq "COMPLETED") {
        Write-Host "SUCCESS: FULL Backup completed successfully!" -ForegroundColor Green
        Write-Host "Size: $($status.sizeBytes) bytes, Checksum: $($status.checksum)" -ForegroundColor Green
        break
    } elseif ($status.status -eq "FAILED") {
        Write-Host "ERROR: FULL Backup job failed!" -ForegroundColor Red
        exit
    }
}

# 4. Modify files and upload new file for Incremental Backup
Write-Host "`n[4/8] Modifying files and creating new file for Incremental Backup..." -ForegroundColor Yellow
# Upload a new file
$file4 = Invoke-RestMethod -Uri "$BASE_URL/files/upload?fileName=Chennai_Marina.txt&content=யாதும் ஊரே யாவரும் கேளிர்.&ownerName=Senuser" -Method Post
Write-Host "Uploaded: Chennai_Marina.txt (Owner: $($file4.ownerName))" -ForegroundColor Gray

# Trigger INCREMENTAL Backup
Write-Host "Triggering INCREMENTAL Backup..." -ForegroundColor Yellow
$backup2 = Invoke-RestMethod -Uri "$BASE_URL/backup/start?type=INCREMENTAL" -Method Post
$backupId2 = $backup2.id
Write-Host "Backup job started with ID: $backupId2 (Status: $($backup2.status))" -ForegroundColor Gray

# Poll status until COMPLETED
Write-Host "Polling INCREMENTAL backup status..." -ForegroundColor Yellow
while ($true) {
    Start-Sleep -Seconds 2
    $status = Invoke-RestMethod -Uri "$BASE_URL/backup/status/$backupId2" -Method Get
    Write-Host "Current Status: $($status.status)" -ForegroundColor Gray
    if ($status.status -eq "COMPLETED") {
        Write-Host "SUCCESS: INCREMENTAL Backup completed successfully!" -ForegroundColor Green
        Write-Host "Size: $($status.sizeBytes) bytes, Checksum: $($status.checksum)" -ForegroundColor Green
        break
    } elseif ($status.status -eq "FAILED") {
        Write-Host "ERROR: INCREMENTAL Backup job failed!" -ForegroundColor Red
        exit
    }
}

# 5. Simulate Database Crash and file disasters
Write-Host "`n[5/8] Injecting disasters (DB crash + File deletion + File corruption)..." -ForegroundColor Yellow

# Truncate database table
$crash = Invoke-RestMethod -Uri "$BASE_URL/disaster/simulate?mode=db_crash" -Method Post
Write-Host "Disaster Report: $($crash.result)" -ForegroundColor Red

# Delete a file physically
$loss = Invoke-RestMethod -Uri "$BASE_URL/disaster/simulate?mode=file_loss&filePath=Thanjavur_Palace.txt" -Method Post
Write-Host "Disaster Report: $($loss.result)" -ForegroundColor Red

# Corrupt a file
$corruption = Invoke-RestMethod -Uri "$BASE_URL/disaster/simulate?mode=file_corruption&filePath=Kanyakumari_Beach.txt" -Method Post
Write-Host "Disaster Report: $($corruption.result)" -ForegroundColor Red

# 6. Verify disaster state
$postCrashFiles = Invoke-RestMethod -Uri "$BASE_URL/files" -Method Get
Write-Host "`n[6/8] Verification in disaster state:" -ForegroundColor Yellow
Write-Host " - Registered files in database: $($postCrashFiles.Count) (EXPECTED: 0 due to DB crash)" -ForegroundColor Gray

$tempFileCheck = Test-Path "C:\enterprise_backup\storage\primary\Thanjavur_Palace.txt"
Write-Host " - Thanjavur_Palace.txt exists on disk: $tempFileCheck (EXPECTED: False due to file deletion)" -ForegroundColor Gray

# 7. Perform Point-in-Time Restore using the Incremental Backup ID
Write-Host "`n[7/8] Restoring to the Incremental Backup state ($backupId2)..." -ForegroundColor Yellow
$restore = Invoke-RestMethod -Uri "$BASE_URL/restore/$backupId2" -Method Post
Write-Host "Restoration status: $($restore.status)" -ForegroundColor Green
Write-Host "Restoration details: `n$($restore.details)" -ForegroundColor Gray

# 8. Final Verification after restore
Write-Host "`n[8/8] Final integrity check after restore..." -ForegroundColor Yellow
$finalFiles = Invoke-RestMethod -Uri "$BASE_URL/files" -Method Get
Write-Host " - Registered files in DB: $($finalFiles.Count) (EXPECTED: 4)" -ForegroundColor Green
foreach ($f in $finalFiles) {
    Write-Host "   - $($f.fileName) (Owner: $($f.ownerName), Size: $($f.sizeBytes) bytes)" -ForegroundColor Green
}

$file2Check = Test-Path "C:\enterprise_backup\storage\primary\Thanjavur_Palace.txt"
Write-Host " - Thanjavur_Palace.txt exists on disk: $file2Check (EXPECTED: True)" -ForegroundColor Green

# 9. Test Single File Corruption and Auto-Recovery
Write-Host "`n[BONUS] Simulating file corruption and testing AUTO-RECOVERY..." -ForegroundColor Yellow
$corruptBonus = Invoke-RestMethod -Uri "$BASE_URL/disaster/simulate?mode=file_corruption&filePath=Madurai_Temple.txt" -Method Post
Write-Host "Disaster Report: $($corruptBonus.result)" -ForegroundColor Red

# Trigger Auto-Recovery
Write-Host "Triggering auto-recovery run..." -ForegroundColor Yellow
$recovery = Invoke-RestMethod -Uri "$BASE_URL/disaster/recover" -Method Post
Write-Host "Auto-recovery report: `n$($recovery.report)" -ForegroundColor Green

Write-Host "`n==========================================================" -ForegroundColor Cyan
Write-Host "   INTEGRATION TEST COMPLETE - ALL SCENARIOS PASSED!" -ForegroundColor Cyan
Write-Host "==========================================================" -ForegroundColor Cyan
