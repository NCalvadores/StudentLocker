# 📚 Student Locker - Architecture & System Structure

**Student Locker** is a native Java Android application built with Material Design 3, Firebase Cloud Infrastructure (Firestore & Firebase Auth), Cloudflare R2 Object Storage (via S3-compatible AWS SDK), and AndroidX Credential Manager. It allows students to manage, organize, and back up academic documents, notes, certificates, and files both offline and across cloud storage.

This document details the internal architecture, component responsibilities, data flow, sequence workflows, database schema, and environment configurations across the application.

---

## 🏛️ High-Level Architectural Pattern

Student Locker follows a clean modular architecture separating the **UI View Layer** (Activities, Fragments, ListAdapters, ViewHolders), **Data Layer** (Local Storage, Cloudflare R2 S3 Uploads, Firestore Metadata Sync), **Domain Models**, and **System Utilities**.

```
                           +-------------------------------------+
                           |            MainActivity             |
                           |    (BottomNavigationView Host)      |
                           +------------------+------------------+
                                              |
        +------------------+------------------+------------------+------------------+
        |                  |                  |                  |                  |
        v                  v                  v                  v                  v
+---------------+  +---------------+  +---------------+  +---------------+  +---------------+
| HomeFragment  |  | FilesFragment |  | FolderFragment|  | SearchFragment|  |SettingsFragment|
+-------+-------+  +-------+-------+  +-------+-------+  +-------+-------+  +-------+-------+
        |                  |                  |                  |                  |
        +------------------+------------------+------------------+                  |
                           |                                                        v
                           v                                              +-------------------+
                +---------------------+                                   | CredentialManager |
                | Realtime Sync &     |                                   |  & Firebase Auth  |
                | File Management     |                                   +-------------------+
                +----------+----------+
                           |
        +------------------+------------------+
        |                                     |
        v                                     v
+-----------------------+         +-----------------------+
|   LocalFileManager    |         |   FirebaseSyncManager |
| (App Internal Storage)|         |  (Firestore Cloud DB) |
+-----------------------+         +-----------+-----------+
                                              |
                                              v
                                  +-----------------------+
                                  |   FileUploadManager   |
                                  |   (Cloudflare R2 S3)  |
                                  +-----------------------+
```

---

## 📂 System Package & Directory Structure

```text
StudentLocker/app/src/main/
├── java/com/ifelse101/studentlocker/
│   ├── StudentLockerApp.java             <-- Application entry point (Firebase initialization)
│   ├── MainActivity.java                 <-- Host Activity & Bottom Navigation Controller
│   ├── model/
│   │   ├── FileModel.java                <-- Document metadata entity (Firestore mapped)
│   │   └── FolderModel.java              <-- Folder metadata entity (Firestore mapped)
│   ├── data/
│   │   ├── local/
│   │   │   └── LocalFileManager.java     <-- Internal file system I/O & directory management
│   │   └── cloud/
│   │       ├── FileUploadManager.java    <-- Cloudflare R2 (S3-compatible) background uploader
│   │       └── FirebaseSyncManager.java  <-- Firestore database CRUD & realtime listeners
│   ├── util/
│   │   ├── FileOpenHelper.java           <-- FileProvider & Intent ACTION_VIEW opener
    │   └── FileMerger.java               <-- 
    │
│   └── fragments/
│       ├── home/
│       │   ├── HomeFragment.java         <-- Storage dashboard, recent files & category list
│       │   ├── RecentFileAdapter.java    <-- ListAdapter for recent documents
│       │   ├── CategoryAdapter.java      <-- Horizontal ListAdapter for document categories
│       │   └── CategoryModel.java        <-- Category UI data model
│       ├── files/
│       │   ├── FilesFragment.java        <-- Document listing & file picker launcher
│       │   └── FileAdapter.java          <-- ListAdapter with DiffUtil & popup action menu
│       ├── folder/
│       │   ├── FolderFragment.java       <-- Folder manager & category file viewer
│       │   └── FolderAdapter.java        <-- ListAdapter for folder items with rename/delete actions
│       ├── search/
│       │   └── SearchFragment.java       <-- Instant document search by query/category
│       └── settings/
│           ├── SettingsFragment.java     <-- Google Auth via Credential Manager & Preferences UI
│           └── ThemeManager.java         <-- Light / Dark / System night mode manager
└── res/
    ├── layout/                           <-- XML Layout resource files for screens and item cards
    ├── menu/bottom_nav_menu.xml          <-- Navigation bar items configuration
    ├── xml/backup_rules.xml              <-- Backup rules configuration
    ├── xml/data_extraction_rules.xml     <-- Android 12+ data extraction rules
    ├── xml/file_paths.xml                <-- FileProvider exposed paths mapping
    └── xml/preferences.xml               <-- App Settings preferences screen definition
```

---

## 🧩 Component Responsibilities & Inner Mechanics

### 1. Application Entry & Host Window
- **[StudentLockerApp.java](file:///C:/Users/User/AndroidStudioProjects/StudentLocker/app/src/main/java/com/ifelse101/studentlocker/StudentLockerApp.java)**: Subclasses `android.app.Application`. Initializes `FirebaseApp` on application boot before any Activity loads.
- **[MainActivity.java](file:///C:/Users/User/AndroidStudioProjects/StudentLocker/app/src/main/java/com/ifelse101/studentlocker/MainActivity.java)**: The single Activity hosting the UI.
  - Enables Android Edge-to-Edge display mode (`EdgeToEdge.enable(this)`).
  - Listens to system window insets (`ViewCompat.setOnApplyWindowInsetsListener`) to apply top system bar and bottom navigation bar padding.
  - Uses `ThemeManager.applyFromPreferences(this)` to enforce saved night mode settings on launch.
  - Houses `BottomNavigationView` (`R.id.bottom_navigation`) and switches fragment containers (`R.id.fragment_container`) using a Java functional factory map (`Map<Integer, Supplier<Fragment>>`).

### 2. Data Management & Synchronization Layer
- **[LocalFileManager.java](file:///C:/Users/User/AndroidStudioProjects/StudentLocker/app/src/main/java/com/ifelse101/studentlocker/data/local/LocalFileManager.java)**:
  - Manages private offline storage located at `context.getFilesDir()/locker_files/`.
  - Performs non-blocking byte stream copying from system `ContentResolver` `Uri` streams into local files using an 8KB buffer.
  - Handles local folder directory creation (`createLocalFolder`), recursive directory deletion (`deleteLocalFolder`), renaming (`renameLocalFolder`), and file renaming (`renameLocalFile`).
  - Includes path traversal protection via filename sanitization (`sanitizeName`) and auto-incrementing file collision avoidance (`getUniqueTargetFile`).
  - Provides offline availability checks (`isFileAvailableOffline`) and account privacy cleanup (`clearAllLocalFiles`).
- **[FileUploadManager.java](file:///C:/Users/User/AndroidStudioProjects/StudentLocker/app/src/main/java/com/ifelse101/studentlocker/data/cloud/FileUploadManager.java)**:
  - Manages file uploads directly to Cloudflare R2 object storage using the S3-compatible AWS SDK for Android (`AmazonS3Client`).
  - Reads R2 credentials (`R2_ACCOUNT_ID`, `R2_ACCESS_KEY_ID`, `R2_SECRET_ACCESS_KEY`, `R2_BUCKET_NAME`, `R2_PUBLIC_DOMAIN`) injected from `local.properties` via `BuildConfig`.
  - Runs tasks asynchronously on a dedicated `ExecutorService` single-thread executor and posts UI updates via `Handler(Looper.getMainLooper())`.
  - Configures S3 path-style access for R2 compliance and builds object keys under `StudentLocker/{userId}/{category}/{timestamp}_{fileName}`.
  - Generates 15-minute presigned PUT URLs to perform direct HTTP streaming uploads, and returns direct public URLs (if custom domain configured) or 7-day presigned GET URLs automatically.
- **[FirebaseSyncManager.java](file:///C:/Users/User/AndroidStudioProjects/StudentLocker/app/src/main/java/com/ifelse101/studentlocker/data/cloud/FirebaseSyncManager.java)**:
  - Interacts with Firebase Firestore for structured database metadata storage.
  - Enforces per-user data isolation under the Firestore hierarchy: `users/{uid}/files/{fileId}` and `users/{uid}/folders/{folderId}`.
  - Provides real-time event listeners (`listenToCloudFiles`, `listenToFolders`) returning snapshot updates via `SyncListCallback` and `FolderListCallback`.
  - Validates document source integrity before syncing to prevent orphan database records.

### 3. Data Entities
- **[FileModel.java](file:///C:/Users/User/AndroidStudioProjects/StudentLocker/app/src/main/java/com/ifelse101/studentlocker/model/FileModel.java)**:
  - Primary POJO representing document metadata synced to Firestore.
  - Fields: `fileId`, `fileName`, `localPath`, `downloadUrl`, `sizeBytes`, `mimeType`, `updatedAt`, `synced`, `category`.
  - Default category: `"General"`.
  - Includes default empty constructor required by Firestore document deserialization (`document.toObject(FileModel.class)`).
- **[FolderModel.java](file:///C:/Users/User/AndroidStudioProjects/StudentLocker/app/src/main/java/com/ifelse101/studentlocker/model/FolderModel.java)**:
  - POJO for document folders/categories.
  - Fields: `folderId`, `name`, `createdAt`, `documentCount`.

### 4. Presentation & Feature Fragments
- **[HomeFragment.java](file:///C:/Users/User/AndroidStudioProjects/StudentLocker/app/src/main/java/com/ifelse101/studentlocker/fragments/home/HomeFragment.java)**:
  - Dashboard displaying user avatar/name (Firebase Auth + Glide), real-time storage quota progress (calculated against a 2 GB total quota), sync status indicator ("Cloud Synced • Updated X ago"), quick action cards ("Upload File", "New Category"), top 5 recent documents (`RecentFileAdapter`), and category list (`CategoryAdapter`).
  - Active category selection routes new file uploads into specific folder directories.
- **[FilesFragment.java](file:///C:/Users/User/AndroidStudioProjects/StudentLocker/app/src/main/java/com/ifelse101/studentlocker/fragments/files/FilesFragment.java)**:
  - Document manager list rendered using `FileAdapter` (`ListAdapter` with `DiffUtil`).
  - Displays cloud sync status badges (`ic_cloud_done` vs `ic_cloud_off`).
  - Triggers system document picker via `ActivityResultContracts.GetContent()`.
  - Supports popup context menu items: **Open**, **Rename**, **Sync to Cloud**, and **Delete**.
  - Respects user auto-sync preference setting; allows manual cloud sync via "Sync Now" button or individual item sync.
- **[FolderFragment.java](file:///C:/Users/User/AndroidStudioProjects/StudentLocker/app/src/main/java/com/ifelse101/studentlocker/fragments/folder/FolderFragment.java)**:
  - Folder grid/list view managed via `FolderAdapter`.
  - Aggregates document counts dynamically across default `"General"` folder, Firestore cloud folders, and local file system subdirectories.
  - Provides dialog prompts (`MaterialAlertDialogBuilder`) for creating, renaming, and deleting folders, and a document list dialog when tapping a folder.
- **[SearchFragment.java](file:///C:/Users/User/AndroidStudioProjects/StudentLocker/app/src/main/java/com/ifelse101/studentlocker/fragments/search/SearchFragment.java)**:
  - Real-time instant search interface.
  - Listens to Firestore cloud files and uses `TextWatcher` on `TextInputEditText` to filter files dynamically by file name or category name (case-insensitive).
- **[SettingsFragment.java](file:///C:/Users/User/AndroidStudioProjects/StudentLocker/app/src/main/java/com/ifelse101/studentlocker/fragments/settings/SettingsFragment.java)**:
  - Integrates AndroidX Credential Manager (`CredentialManager`) with `GetSignInWithGoogleOption` for Google Sign-In.
  - Exchanges Google ID Tokens with Firebase Auth (`GoogleAuthProvider.getCredential()`).
  - Detects account switches and automatically wipes previous user's local disk files and sync timestamps for data privacy (`checkAndHandleUserChange`).
  - Hosts nested `SettingsPreferencesFragment` (`R.xml.preferences`) managing Theme selection (Light / Dark / System), Auto Cloud Sync toggle, Clear App Cache (calculates live cache size), "How Login Works" explanation dialog, and About application info.

### 5. Utilities
- **[FileOpenHelper.java](file:///C:/Users/User/AndroidStudioProjects/StudentLocker/app/src/main/java/com/ifelse101/studentlocker/util/FileOpenHelper.java)**:
  - Resolves file opening requests with offline-first priority.
  - Local First: Checks if `localPath` or folder fallback path exists -> Obtains content URI via Android `FileProvider` (`com.ifelse101.studentlocker.fileprovider`) -> Resolves MIME type (`MimeTypeMap`) -> Launches `Intent.ACTION_VIEW` chooser with `FLAG_GRANT_READ_URI_PERMISSION`.
  - Remote Fallback: If local file does not exist, parses `downloadUrl` and opens default web viewer link.
- **[ThemeManager.java](file:///C:/Users/User/AndroidStudioProjects/StudentLocker/app/src/main/java/com/ifelse101/studentlocker/fragments/settings/ThemeManager.java)**:
  - Bridges PreferenceManager SharedPreferences with `AppCompatDelegate.setDefaultNightMode()` supporting `system`, `light`, and `dark` modes.

---

## 🔄 How Components Communicate & Work Together

Below are the step-by-step operational workflows showing how data and signals flow between system components.

### Sequence 1: File Upload & Dual-Storage Sync Workflow

```mermaid
sequenceDiagram
    autonumber
    actor User
    participant UI as FilesFragment / HomeFragment
    participant SystemPicker as System GetContent Picker
    participant LocalMgr as LocalFileManager
    participant R2Mgr as FileUploadManager
    participant SyncMgr as FirebaseSyncManager
    participant Firestore as Firebase Firestore DB
    participant Listener as Realtime Snapshot Listener

    User->>UI: Tap FAB / Upload Card
    UI->>SystemPicker: launch("*/*")
    SystemPicker-->>UI: Return Selected File Uri
    UI->>UI: Query Uri Display Name & Size
    UI->>LocalMgr: saveFileLocally(uri, fileName, category)
    LocalMgr-->>UI: Return Local File (app/files/locker_files/[cat]/[file])
    alt Auto Sync Enabled & User Logged In
        UI->>R2Mgr: uploadFile(uri, fileName, category, callback)
        R2Mgr->>R2Mgr: Background Executor Thread
        R2Mgr->>R2Mgr: Presigned PUT URL -> Stream Object to R2 ("StudentLocker/{uid}/{cat}")
        R2Mgr-->>UI: Return R2 Public / Presigned Download URL
        UI->>SyncMgr: syncMetadataToCloud(FileModel, callback)
        SyncMgr->>Firestore: set(fileModel) in users/{uid}/files/{fileId}
        Firestore-->>Listener: Trigger Realtime Snapshot Event
        Listener-->>UI: onSuccess(List<FileModel>)
        UI->>UI: Update Adapter & UI Lists
    else Auto Sync Disabled / Offline / Local Category
        UI-->>User: File Saved Locally (Local Only)
    end
```

1. **User Action**: The user selects a document from system storage.
2. **Local Storage**: `LocalFileManager` immediately copies the byte stream to private internal storage under `locker_files/[category]/[filename]`.
3. **Cloudflare R2 Upload**: If auto-sync is enabled and user is logged in, `FileUploadManager` streams the file to Cloudflare R2 object storage asynchronously on a background thread.
4. **Cloud Metadata Sync**: `FirebaseSyncManager` writes document metadata (local path, download link, category, size, timestamp) to Firestore under `users/{uid}/files/{fileId}`.
5. **Real-Time UI Update**: Firestore snapshot listeners emit updated collections to `HomeFragment`, `FilesFragment`, `FolderFragment`, and `SearchFragment`, automatically updating UI lists.

---

### Sequence 2: File Viewing Workflow (Offline-First)

```mermaid
sequenceDiagram
    autonumber
    actor User
    participant UI as FileAdapter / RecentFileAdapter
    participant Helper as FileOpenHelper
    participant FileProv as FileProvider
    participant SystemOS as Android System Intent Chooser

    User->>UI: Tap File Item in List
    UI->>Helper: open(fragment, fileModel)
    alt Local File Exists on Disk
        Helper->>FileProv: getUriForFile(context, "com.ifelse101.studentlocker.fileprovider", localFile)
        FileProv-->>Helper: Return Safe content:// URI
        Helper->>Helper: Resolve MIME Type via MimeTypeMap
        Helper->>SystemOS: startActivity(Intent.ACTION_VIEW with FLAG_GRANT_READ_URI_PERMISSION)
    else Local File Missing
        Helper->>Helper: Parse fileModel.getDownloadUrl()
        Helper->>SystemOS: startActivity(Intent.ACTION_VIEW with Web Link)
    end
```

---

### Sequence 3: Authentication & Privacy Protection Workflow

```mermaid
sequenceDiagram
    autonumber
    actor User
    participant Settings as SettingsFragment
    participant CredMgr as Android CredentialManager
    participant GoogleAuth as Google Identity SDK
    participant FirebaseAuth as Firebase Auth
    participant LocalMgr as LocalFileManager

    User->>Settings: Tap "Sign In with Google"
    Settings->>CredMgr: getCredentialAsync(GetSignInWithGoogleOption)
    CredMgr->>GoogleAuth: Prompt Account Chooser Dialog
    GoogleAuth-->>CredMgr: Return GoogleIdTokenCredential
    CredMgr-->>Settings: Pass Credential Token
    Settings->>FirebaseAuth: signInWithCredential(GoogleAuthProvider.getCredential(idToken, null))
    FirebaseAuth-->>Settings: Return FirebaseUser Session
    opt Account Switched (Different UID)
        Settings->>LocalMgr: clearAllLocalFiles() -> Wipe previous user data for privacy
        Settings->>Settings: Reset local sync timestamps
    end
    Settings->>Settings: Update Profile Header (Name, Email, Avatar via Glide)
    Settings->>Settings: Attach Firestore Realtime Cloud Listeners
```

---

## 💾 Cloud Database Schema (Firestore)

Cloud metadata is stored in Firebase Firestore under per-user sandboxed document paths:

### Files Collection: `users/{uid}/files/{fileId}`
| Field Name | Type | Description |
| :--- | :--- | :--- |
| `fileId` | String | Unique document ID generated by Firestore |
| `fileName` | String | Original display name of the uploaded file |
| `localPath` | String | Absolute path to the file in app private internal storage |
| `downloadUrl` | String | Direct Cloudflare R2 public URL or 7-day presigned S3 GET URL |
| `sizeBytes` | Number | File size in bytes |
| `mimeType` | String | MIME type string (e.g. `application/pdf`, `image/png`) |
| `updatedAt` | Number | Timestamp of last modification in epoch milliseconds |
| `synced` | Boolean | `true` if metadata is synced with Firestore |
| `category` | String | Folder category name (defaults to `"General"`) |

### Folders Collection: `users/{uid}/folders/{folderId}`
| Field Name | Type | Description |
| :--- | :--- | :--- |
| `folderId` | String | Unique folder ID generated by Firestore |
| `name` | String | Custom category / folder name created by user |
| `createdAt` | Number | Folder creation timestamp in epoch milliseconds |
| `documentCount` | Number | Number of documents assigned to this folder |

---

## ⚙️ Build System & Environment Dependencies

### System Requirements
- **IDE**: Android Studio (Ladybug 2024.2.1 / 2026.1 or newer recommended)
- **JDK**: Java 17 (`sourceCompatibility` & `targetCompatibility` set to `JavaVersion.VERSION_17`)
- **Android SDK Target**: SDK 35 (`compileSdk = 35`, `targetSdk = 35`, `minSdk = 26`)
- **Build System**: Gradle 8.8.2 with Android Gradle Plugin (AGP) `8.8.2` and Google Services Plugin `4.5.0`

### Key Dependencies (`gradle/libs.versions.toml` & `app/build.gradle.kts`)
| Library / Artifact | Version | Purpose |
| :--- | :--- | :--- |
| `com.google.firebase:firebase-bom` | `35.0.0` | Firebase Bill of Materials |
| `com.google.firebase:firebase-firestore` | via BOM | Realtime Cloud NoSQL Metadata Database |
| `com.google.firebase:firebase-auth` | via BOM | Firebase User Authentication |
| `com.google.firebase:firebase-analytics` | via BOM | Firebase Analytics |
| `com.google.firebase:firebase-storage` | via BOM | Firebase Storage Integration |
| `com.google.android.libraries.identity.googleid:googleid` | `1.1.1` | Google ID Token Authentication |
| `androidx.credentials:credentials` | `1.3.0` | Android Credential Manager API |
| `androidx.credentials:credentials-play-services-auth` | `1.3.0` | Credential Manager Play Services Auth bridge |
| `com.amazonaws:aws-android-sdk-s3` | `2.81.1` | AWS S3 SDK for Android (Cloudflare R2 Object Storage Client) |
| `com.amazonaws:aws-android-sdk-core` | `2.81.1` | AWS SDK Core for Android |
| `com.github.bumptech.glide:glide` | `4.16.0` | Asynchronous image loading & avatar caching |
| `com.google.android.material:material` | `1.10.0` | Material Design 3 UI components |
| `androidx.preference:preference` | `1.2.1` | Android Preferences screen framework |
| `androidx.activity:activity-ktx` | `1.8.0` | Activity Kotlin extensions & contracts |
| `androidx.appcompat:appcompat` | `1.6.1` | AppCompat compatibility layer |
| `androidx.constraintlayout:constraintlayout` | `2.1.4` | ConstraintLayout UI positioning |
