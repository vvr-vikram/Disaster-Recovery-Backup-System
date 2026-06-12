# Enterprise- Disaster Recovery & Backup System

An Enterprise-level Disaster Recovery and Backup System designed for distributed file storage platforms, built using **Spring Boot**, **MySQL**, and command-line scripts. 


## Key Features

1. **Backup Strategy**: Supports **Full**, **Incremental**, and **Differential** backups.
2. **Parallel Processing**: Employs Java thread pools (`ExecutorService`) to dump the database and package file archives concurrently.
3. **Encryption & Compression**: Compresses files via GZIP/ZIP and encrypts all output archives using AES-256 (CBC mode) with a secure key.
4. **Multi-Region Replication**: Replicates backup archives immediately to simulated S3 locations in India:
   - `ap-south-1` (Mumbai)
   - `ap-south-2` (Hyderabad)
5. **Point-In-Time Restoration**: Computes restoration dependency chains to restore database dumps and sequentially overlay incremental/differential file zip packages.
6. **Data Integrity Validation**: Computes and compares SHA-256 file checksums against database records post-restore.
7. **Disaster Simulation & Self-Healing**: Exposes APIs to simulate database truncations, file deletions, and checksum corruptions, combined with a background cron loop that automatically heals broken files.
8. **Retention Policy**: Runs a daily job to clean up backups older than `N` days (default: 7 days).

---

## Technical Architecture

```mermaid
graph TD
    subgraph REST API & Scheduling
        Controller[BackupController]
        Scheduler[ScheduledBackupService]
    end

    subgraph Service Layer
        BS[BackupService]
        RS[RestoreService]
        DS[DisasterSimulationService]
    end

    subgraph Security & Compression
        Crypto[CryptoUtils AES-256]
        Hash[HashUtils SHA-256]
        Compress[CompressionUtils GZIP/ZIP]
    end

    subgraph Storage
        DB[(MySQL: disaster_recovery_db)]
        PrimaryStore[(C:/enterprise_backup/storage/primary)]
        BackupLocal[(C:/enterprise_backup/storage/backup/local)]
        S3Mumbai[(C:/enterprise_backup/storage/backup/s3_mumbai)]
        S3Hyderabad[(C:/enterprise_backup/storage/backup/s3_hyderabad)]
    end

    Controller --> BS & RS & DS
    Scheduler --> BS & DS
    BS & RS --> Crypto & Hash & Compress
    BS --> DB & BackupLocal & S3Mumbai & S3Hyderabad
    RS --> DB & PrimaryStore & BackupLocal
    DS --> DB & PrimaryStore & RS
```

---

## Database Schema

The system automatically manages three tables in MySQL:

### 1. `backup_metadata`
Stores the records of all executed backups.
* `id` (VARCHAR(36)): Unique UUID string.
* `type` (VARCHAR(50)): FULL, INCREMENTAL, or DIFFERENTIAL.
* `timestamp` (DATETIME): Time the backup was started.
* `location` (VARCHAR(512)): Local directory containing backup archives.
* `status` (VARCHAR(50)): PENDING, IN_PROGRESS, COMPLETED, or FAILED.
* `checksum` (VARCHAR(64)): Aggregate SHA-256 checksum of the backup files.
* `size_bytes` (BIGINT): Total size of the encrypted archives.
* `parent_backup_id` (VARCHAR(36)): Reference to the base FULL backup.

### 2. `restore_logs`
Logs the Point-In-Time restoration runs.
* `id` (BIGINT, Auto-Increment, PK)
* `backup_id` (VARCHAR(36)): The backup UUID being restored.
* `status` (VARCHAR(50)): IN_PROGRESS, COMPLETED, COMPLETED_WITH_WARNINGS, or FAILED.
* `restore_time` (DATETIME): Restoration timestamp.
* `details` (TEXT): Detailed step-by-step audit logs and integrity checks.

### 3. `user_files`
Tracks user files in the distributed file platform.
* `id` (BIGINT, Auto-Increment, PK)
* `file_name` (VARCHAR(255))
* `file_path` (VARCHAR(255), Unique)
* `checksum` (VARCHAR(64)): SHA-256 checksum of the healthy file.
* `size_bytes` (BIGINT)
* `owner_name` (VARCHAR(255)): Human user name (uses human user names like `Anbarasan`).
* `uploaded_at` (DATETIME)
* `is_deleted` (BOOLEAN): Soft delete flag.

---

## API Documentation

### Backup Operations

#### 1. Start a Backup
* **Endpoint**: `POST /api/backup/start`
* **Query Parameters**:
  - `type` (optional): `FULL` (default), `INCREMENTAL`, or `DIFFERENTIAL`
* **Response**: `200 OK` (BackupMetadata JSON)

#### 2. Get Backup Status
* **Endpoint**: `GET /api/backup/status/{id}`
* **Response**: `200 OK` (BackupMetadata JSON) or `404 Not Found`

#### 3. List All Backups
* **Endpoint**: `GET /api/backups`
* **Response**: `200 OK` (List of BackupMetadata JSON)

---

### Restore Operations

#### 4. Restore from Backup
* **Endpoint**: `POST /api/restore/{backupId}`
* **Response**: `200 OK` (RestoreLog JSON with validation audit)

#### 5. Get Restore Log Status
* **Endpoint**: `GET /api/restore/status/{id}`
* **Response**: `200 OK` (RestoreLog JSON) or `404 Not Found`

#### 6. List All Restore Logs
* **Endpoint**: `GET /api/restores`
* **Response**: `200 OK` (List of RestoreLog JSON)

---

### Disaster Simulation & Self-Healing

#### 7. Simulate System Failure
* **Endpoint**: `POST /api/disaster/simulate`
* **Query Parameters**:
  - `mode`: `db_crash` (truncates file registry), `file_loss` (deletes file physically), or `file_corruption` (overwrites file with garbage data).
  - `filePath` (required for file_loss/corruption): relative path of file.
* **Response**: `200 OK` (Simulation Details JSON)

#### 8. Manually Trigger Self-Healing Auto-Recovery
* **Endpoint**: `POST /api/disaster/recover`
* **Response**: `200 OK` (Recovery Report JSON)

---

### Mock Storage Helper

#### 9. Upload Test File
* **Endpoint**: `POST /api/files/upload`
* **Query Parameters**:
  - `fileName`: name of file (e.g. `Kanchi_Silk.txt`)
  - `content`: content string.
  - `ownerName`: owner name (preferably a user name like `Anbarasan`).
* **Response**: `200 OK` (UserFile JSON)

---

## Setup & Running Guide

### 1. Prerequisites
- **Java SE Development Kit (JDK)**: Version 11 or later (Tested on JDK 25)
- **MySQL Database**: Installed locally on port `3306`. Create database settings:
  - User: `root`
  - Password: `1254`
  - (The application will automatically create the database `disaster_recovery_db` if it does not exist.)

### 2. File Directory Structures
The application uses directories on the `C:` drive for backups and storage:
- `C:/enterprise_backup/storage/primary` (Active storage directory)
- `C:/enterprise_backup/storage/backup/local` (Encrypted backups)
- `C:/enterprise_backup/storage/backup/s3_mumbai` (Replicated store 1)
- `C:/enterprise_backup/storage/backup/s3_hyderabad` (Replicated store 2)

*Note: These paths are created automatically on startup.*

### 3. Run in Eclipse IDE
1. Open Eclipse.
2. Select **File -> Import...**
3. Select **Maven -> Existing Maven Projects** and click **Next**.
4. Browse to the root directory `enterprise-backup-system` and click **Finish**.
5. Once imported, right-click the project folder and select **Run As -> Java Application**. Select `KappagamBackupApplication` as the entry class.

### 4. Running via Command Line
To run the server via command line:
```powershell
# Navigate to project root
cd c:\Users\vikra.VIGNESHXBS-HP\eclipse-workspace\enterprise-backup-system
# Run Spring Boot app
.\mvnw.cmd spring-boot:run
```

---

## Manual Standalone Scripts

Located in the `scripts/` directory:

### 1. `backup_db.bat`
A standalone Windows Batch script to trigger manual MySQL exports. It:
1. Performs a schema + data dump via `mysqldump`.
2. Packages the SQL dump into a `.zip` archive via PowerShell commands.
3. Cleans up intermediate sql files.
*Usage*: Simply double-click `scripts/backup_db.bat`.

### 2. `restore_db.bat`
A standalone Windows Batch script to restore manual database exports. It:
1. Prompts for the path to the backup `.zip` file.
2. Extracts it.
3. Imports the SQL commands back to `disaster_recovery_db` using the MySQL CLI.
*Usage*: Double-click `scripts/restore_db.bat` and follow prompts.
