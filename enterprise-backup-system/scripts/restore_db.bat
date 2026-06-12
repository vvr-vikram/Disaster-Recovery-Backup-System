@echo off
SETLOCAL EnableDelayedExpansion

:: --- Configuration Settings ---
SET DB_USER=root
SET DB_PASS=1254
SET DB_NAME=disaster_recovery_db
SET MYSQL_PATH=C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe
SET TEMP_DIR=C:\enterprise_backup\storage\temp

echo ==========================================================
echo   KAPPAGAM ENTERPRISE BACKUP SYSTEM - DATABASE RESTORE
echo ==========================================================
echo Target DB: %DB_NAME%
echo ==========================================================

:: Ask user for backup zip file path
set /p ZIP_PATH="Enter the full path to the backup .zip file: "

if not exist "%ZIP_PATH%" (
    echo [ERROR] Backup file does not exist: %ZIP_PATH%
    exit /b 1
)

:: Create temp directory if it doesn't exist
if not exist "%TEMP_DIR%" (
    mkdir "%TEMP_DIR%"
)

set TEMP_SQL_DIR=%TEMP_DIR%\restore_temp
if exist "%TEMP_SQL_DIR%" (
    rmdir /s /q "%TEMP_SQL_DIR%"
)
mkdir "%TEMP_SQL_DIR%"

echo [1/3] Extracting SQL dump from zip using PowerShell...
powershell -Command "Expand-Archive -Path '%ZIP_PATH%' -DestinationPath '%TEMP_SQL_DIR%' -Force"

:: Find the .sql file in the extracted directory
for /f "delims=" %%i in ('dir /b /s "%TEMP_SQL_DIR%\*.sql" 2^>nul') do set SQL_FILE=%%i

if "%SQL_FILE%"=="" (
    echo [ERROR] No .sql file found in the zip archive!
    exit /b 1
)
echo [SUCCESS] Extracted SQL File: %SQL_FILE%

echo [2/3] Restoring database to MySQL...
"%MYSQL_PATH%" -u%DB_USER% -p%DB_PASS% -e "CREATE DATABASE IF NOT EXISTS %DB_NAME%;"
"%MYSQL_PATH%" -u%DB_USER% -p%DB_PASS% %DB_NAME% < "%SQL_FILE%"

if %ERRORLEVEL% NEQ 0 (
    echo [ERROR] Database restore failed!
    exit /b %ERRORLEVEL%
)
echo [SUCCESS] Database restore successfully executed.

echo [3/3] Cleaning up temporary SQL files...
rmdir /s /q "%TEMP_SQL_DIR%"

echo ==========================================================
echo   RESTORE COMPLETED SUCCESSFULLY.
echo ==========================================================
pause
