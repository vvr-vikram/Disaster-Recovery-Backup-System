@echo off
SETLOCAL EnableDelayedExpansion

:: --- Configuration Settings ---
SET DB_USER=root
SET DB_PASS=1254
SET DB_NAME=disaster_recovery_db
SET MYSQL_DUMP_PATH=C:\Program Files\MySQL\MySQL Server 8.0\bin\mysqldump.exe
SET BACKUP_DIR=C:\enterprise_backup\storage\backup\local

echo ==========================================================
echo   KAPPAGAM ENTERPRISE BACKUP SYSTEM - DATABASE BACKUP
echo ==========================================================
echo DB Name  : %DB_NAME%
echo DB User  : %DB_USER%
echo ==========================================================

:: Create Backup Directory if it doesn't exist
if not exist "%BACKUP_DIR%" (
    echo Creating Backup Directory: %BACKUP_DIR%
    mkdir "%BACKUP_DIR%"
)

:: Generate Timestamp for Filename
for /f "tokens=2-4 delims=/ " %%a in ('date /t') do (set mydate=%%c%%a%%b)
for /f "tokens=1-2 delims=: " %%a in ('time /t') do (set mytime=%%a%%b)
:: Trim whitespace from time
set mytime=%mytime: =0%
set TIMESTAMP=%date:~10,4%%date:~4,2%%date:~7,2%_%time:~0,2%%time:~3,2%%time:~6,2%
set TIMESTAMP=%TIMESTAMP: =0%

set SQL_FILE=%BACKUP_DIR%\manual_db_dump_%TIMESTAMP%.sql
set ZIP_FILE=%SQL_FILE%.zip

echo [1/3] Running mysqldump...
"%MYSQL_DUMP_PATH%" -u%DB_USER% -p%DB_PASS% --databases %DB_NAME% --result-file="%SQL_FILE%"

if %ERRORLEVEL% NEQ 0 (
    echo [ERROR] Database dump failed!
    exit /b %ERRORLEVEL%
)
echo [SUCCESS] SQL dump created: %SQL_FILE%

echo [2/3] Compressing SQL dump using PowerShell...
powershell -Command "Compress-Archive -Path '%SQL_FILE%' -DestinationPath '%ZIP_FILE%' -Force"

if %ERRORLEVEL% NEQ 0 (
    echo [ERROR] Compression failed!
    exit /b %ERRORLEVEL%
)
echo [SUCCESS] Compressed archive created: %ZIP_FILE%

echo [3/3] Cleaning up temporary SQL file...
del "%SQL_FILE%"

echo ==========================================================
echo   BACKUP COMPLETE: %ZIP_FILE%
echo ==========================================================
pause
