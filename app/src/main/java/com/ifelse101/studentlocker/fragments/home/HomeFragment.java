package com.ifelse101.studentlocker.fragments.home;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.text.format.Formatter;
import android.util.Log;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.preference.PreferenceManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.imageview.ShapeableImageView;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.ListenerRegistration;

import com.ifelse101.studentlocker.R;
import com.ifelse101.studentlocker.model.FileModel;
import com.ifelse101.studentlocker.data.cloud.FileUploadManager;
import com.ifelse101.studentlocker.util.FileMerger;
import com.ifelse101.studentlocker.util.FileOpenHelper;
import com.ifelse101.studentlocker.data.local.LocalFileManager;
import com.ifelse101.studentlocker.model.FolderModel;
import com.ifelse101.studentlocker.data.cloud.FirebaseSyncManager;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Fragment responsible for displaying the student locker home dashboard,
 * including user profile summary, real-time storage quota usage overview,
 * quick action buttons (upload, create folder), recent files list, and
 * document categories.
 */
@SuppressWarnings({"TextBlockMigration", "ReassignedVariable", "SetTextI18n", "IfCanBeSwitch"})
public class HomeFragment extends Fragment {

    // ------------------------------------------------------------------
    // Constants & Fields
    // ------------------------------------------------------------------

    // Logcat debugging tag
    private static final String TAG = "HomeFragment";
    // Total storage quota allowed per user (2 GB in bytes)
    private static final long TOTAL_STORAGE_BYTES = 2L * 1024 * 1024 * 1024;
    // SharedPreference key for last successful sync timestamp
    private static final String PREF_SYNC_TIME = "last_sync_timestamp";

    // Handler and Runnable for periodic sync status timer updates (time ago)
    private final Handler syncTimerHandler = new Handler(Looper.getMainLooper());
    private Runnable syncTimerRunnable;

    // Sync state indicators
    private long lastSyncTimestamp = 0;
    private boolean isSyncing = false;
    private boolean syncFailed = false;

    // UI View References - User Header & Sync Status
    private ShapeableImageView imgHomeAvatar;
    private TextView tvName;
    private TextView tvSyncStatus;
    private MaterialButton btnSyncNow;

    // UI View References - Storage Overview Card
    private TextView tvStorageRatio;
    private LinearProgressIndicator progressStorage;
    private TextView tvStorageFree;

    // UI View References - Action Cards
    private MaterialCardView cardUpload;
    private MaterialCardView cardNewFolder;

    // UI View References - Recent Files & Categories Lists
    private TextView tvNoRecentFiles;
    private RecyclerView rvRecentFiles;
    private TextView tvNoCategories;
    private RecyclerView rvCategories;

    // Data Management Services
    private LocalFileManager localFileManager;
    private FileUploadManager fileUploadManager;
    private FirebaseSyncManager firebaseSyncManager;

    // Firestore Realtime Listener Registrations
    private ListenerRegistration syncListener;
    private ListenerRegistration folderListener;

    // RecyclerView Adapters
    private RecentFileAdapter recentFileAdapter;
    private CategoryAdapter categoryAdapter;

    // Active file category filter and cached file/folder records
    private String activeCategory = FileModel.DEFAULT_CATEGORY;
    private final List<FolderModel> savedFolders = new ArrayList<>();
    private List<FileModel> cachedFiles = new ArrayList<>();

    /**
     * ActivityResultLauncher to handle file picker result and save/upload document.
     */
    private final ActivityResultLauncher<String> uploadFile = registerForActivityResult(
            new ActivityResultContracts.GetContent(),
            this::handleFileSelected
    );

    /**
     * Default constructor binding HomeFragment to layout fragment_home.xml.
     */
    public HomeFragment() {
        super(R.layout.fragment_home);
    }

    // ------------------------------------------------------------------
    // Lifecycle Methods
    // ------------------------------------------------------------------

    /**
     * Called immediately after view inflation. Binds views, initializes managers,
     * loads user profile data, sets up action listeners, and starts real-time sync.
     *
     * @param view               Root layout view.
     * @param savedInstanceState Saved instance state bundle.
     */
    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        // Bind view components from XML layout
        bindViews(view);
        // Initialize file managers, adapters, and load stored sync preference timestamp
        initManagersAndAdapters();
        // Load logged-in Firebase user profile information (name, profile picture)
        loadUserData();
        // Setup click listeners for sync button and quick action cards
        setupListeners();
        // Begin real-time listeners for cloud files and folders
        startRealtimeSync();
    }

    /**
     * Starts the periodic timer to update the "Cloud Synced • Xm ago" status text on resume.
     */
    @Override
    public void onResume() {
        super.onResume();
        startSyncTimer();
    }

    /**
     * Stops the periodic sync status timer on fragment pause to save CPU cycles.
     */
    @Override
    public void onPause() {
        super.onPause();
        stopSyncTimer();
    }

    /**
     * Cleans up background handlers, Firestore listeners, and unbinds view references
     * to prevent memory leaks when the fragment view is destroyed.
     */
    @Override
    public void onDestroyView() {
        super.onDestroyView();
        // Stop periodic sync status timer
        stopSyncTimer();
        // Detach Firestore realtime cloud listeners
        stopRealtimeSync();

        // Release UI view references to allow garbage collection
        imgHomeAvatar = null;
        tvName = null;
        tvSyncStatus = null;
        btnSyncNow = null;

        tvStorageRatio = null;
        progressStorage = null;
        tvStorageFree = null;

        cardUpload = null;
        cardNewFolder = null;

        tvNoRecentFiles = null;
        rvRecentFiles = null;
        tvNoCategories = null;
        rvCategories = null;
    }

    // ------------------------------------------------------------------
    // Initialization & UI Setup
    // ------------------------------------------------------------------

    /**
     * Binds UI view component references from the inflated XML layout view tree.
     *
     * @param view Root layout view.
     */
    private void bindViews(View view) {
        imgHomeAvatar = view.findViewById(R.id.imgHomeAvatar);
        tvName = view.findViewById(R.id.tvUserName);
        tvSyncStatus = view.findViewById(R.id.tvSyncStatus);
        btnSyncNow = view.findViewById(R.id.btnSyncNow);

        tvStorageRatio = view.findViewById(R.id.tvStorageRatio);
        progressStorage = view.findViewById(R.id.progressStorage);
        tvStorageFree = view.findViewById(R.id.tvStorageFree);

        cardUpload = view.findViewById(R.id.cardUpload);
        cardNewFolder = view.findViewById(R.id.cardNewFolder);

        tvNoRecentFiles = view.findViewById(R.id.tvNoRecentFiles);
        rvRecentFiles = view.findViewById(R.id.rvRecentFiles);
        tvNoCategories = view.findViewById(R.id.tvNoCategories);
        rvCategories = view.findViewById(R.id.rvCategories);
    }

    /**
     * Instantiates data managers, loads sync preference, and sets up RecyclerView adapters.
     */
    private void initManagersAndAdapters() {
        // Initialize local, Cloudflare R2, and Firebase sync storage managers
        localFileManager = new LocalFileManager(requireContext());
        fileUploadManager = new FileUploadManager(requireContext());
        firebaseSyncManager = new FirebaseSyncManager();

        // Load persisted last sync timestamp from shared preferences
        SharedPreferences prefs = requireContext().getSharedPreferences("sync_prefs", Context.MODE_PRIVATE);
        lastSyncTimestamp = prefs.getLong(PREF_SYNC_TIME, 0);

        // Setup Recent Files RecyclerView adapter and item click listener to open files
        recentFileAdapter = new RecentFileAdapter();
        rvRecentFiles.setLayoutManager(new LinearLayoutManager(requireContext()));
        rvRecentFiles.setAdapter(recentFileAdapter);
        recentFileAdapter.setOnFileClickListener(file -> FileOpenHelper.open(this, file));

        // Setup Document Categories RecyclerView adapter and category select listener
        categoryAdapter = new CategoryAdapter();
        rvCategories.setLayoutManager(new LinearLayoutManager(requireContext(), RecyclerView.HORIZONTAL, false));
        rvCategories.setAdapter(categoryAdapter);
        categoryAdapter.setOnCategoryClickListener(category -> {
            activeCategory = category.getName();
            Toast.makeText(requireContext(), "Category '" + category.getName() + "' selected for uploads.", Toast.LENGTH_SHORT).show();
        });
    }

    /**
     * Fetches currently authenticated Firebase user profile details (display name and photo)
     * and updates the header UI elements.
     */
    private void loadUserData() {
        FirebaseUser currentUser = FirebaseAuth.getInstance().getCurrentUser();
        if (currentUser != null) {
            // User is signed in: populate display name or fallback
            String name = currentUser.getDisplayName();
            tvName.setText(name != null && !name.isEmpty() ? name : getString(R.string.default_user_name));

            // Load user profile picture using Glide library with placeholder fallbacks
            Glide.with(this)
                    .load(currentUser.getPhotoUrl())
                    .placeholder(R.drawable.ic_person)
                    .error(R.drawable.ic_person)
                    .fallback(R.drawable.ic_person)
                    .into(imgHomeAvatar);
        } else {
            // User is not signed in: show default anonymous state
            tvName.setText(R.string.default_user_name);
            imgHomeAvatar.setImageResource(R.drawable.ic_person);
            tvSyncStatus.setText(R.string.not_signed_in);
        }
    }

    /**
     * Attaches click handlers to Sync Now button, Upload Card, and New Folder Card.
     */
    private void setupListeners() {
        // Manual Cloud Sync button listener
        if (btnSyncNow != null) {
            btnSyncNow.setOnClickListener(v -> syncCloudStorage());
        }

        // Upload File Card click listener -> opens system document picker
        if (cardUpload != null) {
            cardUpload.setOnClickListener(v -> uploadFile.launch("*/*"));
        }

        // Create New Folder / Category Card click listener -> displays creation dialog
        if (cardNewFolder != null) {
            cardNewFolder.setOnClickListener(v -> showCreateFolderDialog());
        }
    }

    // ------------------------------------------------------------------
    // Realtime Cloud & Local Sync
    // ------------------------------------------------------------------

    /**
     * Registers real-time listeners with Firestore to receive live updates for cloud files
     * and user folders, re-rendering the dashboard on changes.
     */
    private void startRealtimeSync() {
        FirebaseUser currentUser = FirebaseAuth.getInstance().getCurrentUser();
        if (currentUser == null) {
            // If user is not logged in, render local dashboard state only
            updateSyncStatusDisplay();
            renderDashboardData(Collections.emptyList());
            return;
        }

        // Listen for real-time changes to user's files in Firestore
        syncListener = firebaseSyncManager.listenToCloudFiles(new FirebaseSyncManager.SyncListCallback() {
            @Override
            public void onSuccess(List<FileModel> files) {
                if (!isAdded()) return;
                cachedFiles = files;
                isSyncing = false;
                syncFailed = false;

                // Set initial sync timestamp on first data fetch
                if (lastSyncTimestamp == 0) {
                    updateLastSyncTime(System.currentTimeMillis());
                }

                // Render dashboard metrics, recent files, and categories
                renderDashboardData(files);
                updateSyncStatusDisplay();
            }

            @Override
            public void onError(Exception e) {
                if (!isAdded()) return;
                isSyncing = false;
                syncFailed = true;
                updateSyncStatusDisplay();
                Log.e(TAG, "Failed to listen to cloud files", e);
                renderDashboardData(Collections.emptyList());
            }
        });

        // Listen for real-time updates to user's folders in Firestore
        folderListener = firebaseSyncManager.listenToFolders(new FirebaseSyncManager.FolderListCallback() {
            @Override
            public void onSuccess(List<FolderModel> folders) {
                if (!isAdded()) return;
                savedFolders.clear();
                savedFolders.addAll(folders);
                renderDashboardData(cachedFiles);
            }

            @Override
            public void onError(Exception e) {
                if (!isAdded()) return;
                Log.e(TAG, "Failed to listen to folders", e);
            }
        });
    }

    /**
     * Unregisters active Firestore listener registrations to stop listening for updates.
     */
    private void stopRealtimeSync() {
        if (syncListener != null) {
            syncListener.remove();
            syncListener = null;
        }
        if (folderListener != null) {
            folderListener.remove();
            folderListener = null;
        }
    }

    /**
     * Triggers a manual cloud sync fetch operation to synchronize local and cloud files.
     */
    private void syncCloudStorage() {
        FirebaseUser currentUser = FirebaseAuth.getInstance().getCurrentUser();
        if (currentUser == null) {
            Toast.makeText(requireContext(), "Please sign in to sync.", Toast.LENGTH_SHORT).show();
            return;
        }

        isSyncing = true;
        updateSyncStatusDisplay();
        Toast.makeText(requireContext(), "Syncing cloud storage...", Toast.LENGTH_SHORT).show();

        firebaseSyncManager.fetchCloudFiles(new FirebaseSyncManager.SyncListCallback() {
            @Override
            public void onSuccess(List<FileModel> files) {
                if (!isAdded()) return;
                isSyncing = false;
                updateLastSyncTime(System.currentTimeMillis());
                cachedFiles = files;
                renderDashboardData(files);
                updateSyncStatusDisplay();
                Toast.makeText(requireContext(), "Synced " + files.size() + " documents from Cloud.", Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onError(Exception e) {
                if (!isAdded()) return;
                isSyncing = false;
                syncFailed = true;
                updateSyncStatusDisplay();
                Toast.makeText(requireContext(), "Sync failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            }
        });
    }

    /**
     * Merges cloud file records with local file system records to eliminate duplicates.
     *
     * @param cloudFiles List of files fetched from Firestore.
     * @return Merged list of unique FileModel items.
     */
    private List<FileModel> mergeLocalAndCloudFiles(@NonNull List<FileModel> cloudFiles) {
        return FileMerger.merge(cloudFiles, localFileManager.getLocalFileModels());
    }

    // ------------------------------------------------------------------
    // Dashboard Data Rendering
    // ------------------------------------------------------------------

    /**
     * Calculates storage metrics, sync status, recent documents list, and document categories,
     * updating the home dashboard UI elements.
     *
     * @param cloudFiles Cloud files returned from Firestore.
     */
    private void renderDashboardData(@NonNull List<FileModel> cloudFiles) {
        // Merge cloud records with local storage files
        List<FileModel> allFiles = mergeLocalAndCloudFiles(cloudFiles);

        // --------------------------------------------------------------
        // 1. Calculate and Update Storage Overview (Used / Free Quota)
        // --------------------------------------------------------------
        long totalBytes = 0;
        for (FileModel f : allFiles) {
            totalBytes += f.getSizeBytes();
        }

        // Format used bytes vs total quota bytes strings
        String usedStr = Formatter.formatShortFileSize(requireContext(), totalBytes);
        String quotaStr = Formatter.formatShortFileSize(requireContext(), TOTAL_STORAGE_BYTES);
        tvStorageRatio.setText(getString(R.string.storage_ratio_format, usedStr, quotaStr));

        // Update progress bar percentage (0 to 100%)
        int progress = (int) Math.min(100, (totalBytes * 100) / TOTAL_STORAGE_BYTES);
        progressStorage.setProgress(progress);

        // Calculate free remaining storage
        long freeBytes = Math.max(0, TOTAL_STORAGE_BYTES - totalBytes);
        String freeStr = Formatter.formatShortFileSize(requireContext(), freeBytes);
        tvStorageFree.setText(getString(R.string.storage_free_format, freeStr));

        // --------------------------------------------------------------
        // 2. Update Sync Status Indicator Label
        // --------------------------------------------------------------
        updateSyncStatusDisplay();

        // --------------------------------------------------------------
        // 3. Render Recent Documents (Sorted by timestamp, top 5 items)
        // --------------------------------------------------------------
        if (allFiles.isEmpty()) {
            tvNoRecentFiles.setVisibility(View.VISIBLE);
            rvRecentFiles.setVisibility(View.GONE);
            recentFileAdapter.setFiles(Collections.emptyList());
        } else {
            tvNoRecentFiles.setVisibility(View.GONE);
            rvRecentFiles.setVisibility(View.VISIBLE);

            // Sort files in descending order of updated timestamp (newest first)
            List<FileModel> sortedFiles = new ArrayList<>(allFiles);
            sortedFiles.sort((a, b) -> Long.compare(b.getUpdatedAt(), a.getUpdatedAt()));

            // Extract up to top 5 recent files for the home overview
            List<FileModel> recentFiles = sortedFiles.subList(0, Math.min(sortedFiles.size(), 5));
            recentFileAdapter.setFiles(recentFiles);
        }

        // --------------------------------------------------------------
        // 4. Render Document Categories & Document Counts
        // --------------------------------------------------------------
        Map<String, Integer> categoryCounts = getStringIntegerMap(allFiles);

        if (categoryCounts.isEmpty()) {
            tvNoCategories.setVisibility(View.VISIBLE);
            rvCategories.setVisibility(View.GONE);
            categoryAdapter.setCategories(Collections.emptyList());
        } else {
            tvNoCategories.setVisibility(View.GONE);
            rvCategories.setVisibility(View.VISIBLE);

            // Convert map entries to list of CategoryModel objects
            List<CategoryModel> categories = new ArrayList<>();
            categoryCounts.forEach((key, count) -> categories.add(new CategoryModel(key, count)));
            categoryAdapter.setCategories(categories);
        }
    }

    /**
     * Builds a map of category names to document count, integrating default category,
     * Firestore cloud folders, local folders, and actual file counts.
     *
     * @param files Combined list of local and cloud files.
     * @return Map linking category names to document count integers.
     */
    @NonNull
    private Map<String, Integer> getStringIntegerMap(@NonNull List<FileModel> files) {
        Map<String, Integer> categoryCounts = new LinkedHashMap<>();

        // Add default category "General"
        categoryCounts.put(FileModel.DEFAULT_CATEGORY, 0);

        // Add user-created folders from Firestore cloud database
        for (FolderModel folder : savedFolders) {
            if (folder.getName() != null && !folder.getName().trim().isEmpty()) {
                categoryCounts.put(folder.getName().trim(), 0);
            }
        }
        // Add local folders from app disk storage
        for (String localFolderName : localFileManager.getLocalFolderNames()) {
            categoryCounts.putIfAbsent(localFolderName, 0);
        }

        // Count documents per category
        for (FileModel f : files) {
            String cat = f.getCategory() != null && !f.getCategory().trim().isEmpty() ? f.getCategory().trim() : FileModel.DEFAULT_CATEGORY;
            categoryCounts.merge(cat, 1, Integer::sum);
        }
        return categoryCounts;
    }

    // ------------------------------------------------------------------
    // User Actions: File Upload & Folder Creation
    // ------------------------------------------------------------------

    /**
     * Shows an alert dialog prompting user to enter a name for a new document category/folder,
     * creating it locally and syncing folder metadata to Firestore.
     */
    private void showCreateFolderDialog() {
        EditText input = new EditText(requireContext());
        input.setHint("e.g. ID Documents, Certificates, Receipts");
        input.setPadding(32, 16, 32, 16);

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Create New Category / Folder")
                .setMessage("Enter category name for your documents:")
                .setView(input)
                .setPositiveButton("Create", (dialog, which) -> {
                    String folderName = input.getText().toString().trim();
                    if (!folderName.isEmpty()) {
                        // Set active category to newly created folder
                        activeCategory = folderName;
                        // Create local directory
                        localFileManager.createLocalFolder(folderName);

                        // Construct FolderModel for cloud sync
                        FolderModel folderModel = new FolderModel(
                                null,
                                folderName,
                                System.currentTimeMillis(),
                                0
                        );

                        // Sync folder record to Firestore cloud
                        firebaseSyncManager.syncFolderToCloud(folderModel, new FirebaseSyncManager.SyncCallback() {
                            @Override
                            public void onSuccess() {
                                if (!isAdded()) return;
                                Toast.makeText(requireContext(), "Folder '" + folderName + "' created & synced!", Toast.LENGTH_SHORT).show();
                            }

                            @Override
                            public void onError(Exception e) {
                                if (!isAdded()) return;
                                Toast.makeText(requireContext(), "Folder '" + folderName + "' created locally.", Toast.LENGTH_SHORT).show();
                            }
                        });

                        // Refresh dashboard UI
                        renderDashboardData(cachedFiles);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /**
     * Processes document selected via file picker, saves copy into local storage,
     * and initiates Cloudflare R2 upload & Firestore sync if auto-sync is enabled.
     *
     * @param uri Uri of file picked by user.
     */
    private void handleFileSelected(@Nullable Uri uri) {
        if (uri == null) return;

        // Resolve display name and file size from Uri metadata
        String fileName = getFileNameFromUri(uri);
        long fileSize = getFileSizeFromUri(uri);

        Toast.makeText(requireContext(), "Saving " + fileName + " to '" + activeCategory + "'...", Toast.LENGTH_SHORT).show();

        // Save selected file into app's private local disk storage
        File localFile = localFileManager.saveFileLocally(uri, fileName, activeCategory);
        if (fileSize <= 0 && localFile != null && localFile.exists()) {
            fileSize = localFile.length();
        }

        // Verify local file creation success
        if (localFile == null || !localFile.exists()) {
            Toast.makeText(requireContext(), "Could not save the file locally. Please try again.", Toast.LENGTH_SHORT).show();
            return;
        }

        // Refresh UI dashboard data
        renderDashboardData(cachedFiles);

        // Files in 'General' category stay local-only
        if (FileModel.isGeneralCategory(activeCategory)) {
            Toast.makeText(requireContext(),
                    "Saved locally in 'General'. General files stay local-only.", Toast.LENGTH_SHORT).show();
            return;
        }

        // Check if Firebase user is authenticated
        FirebaseUser currentUser = FirebaseAuth.getInstance().getCurrentUser();
        if (currentUser == null) {
            Toast.makeText(requireContext(), "Saved locally in '" + activeCategory + "'. Sign in to upload to cloud.", Toast.LENGTH_SHORT).show();
            return;
        }

        // Check user preferences for auto-sync setting
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(requireContext());
        if (!prefs.getBoolean("auto_sync", true)) {
            Toast.makeText(requireContext(), getString(R.string.auto_sync_off_notice, activeCategory), Toast.LENGTH_SHORT).show();
            return;
        }

        // Trigger Cloudflare R2 upload
        final long finalFileSize = fileSize;
        fileUploadManager.uploadFile(uri, fileName, activeCategory, new FileUploadManager.UploadCallback() {
            @Override
            public void onProgress(double percent) { }

            @Override
            public void onSuccess(String downloadUrl, String storageKey) {
                if (!isAdded()) return;
                // Upload successful -> persist file metadata in Firestore cloud database
                persistCloudMetadata(fileName, localFile, downloadUrl, storageKey, finalFileSize, uri);
            }

            @Override
            public void onError(Exception e) {
                if (!isAdded()) return;
                Toast.makeText(requireContext(),
                        "Saved locally in '" + activeCategory + "'. Cloud upload failed.",
                        Toast.LENGTH_SHORT).show();
            }
        });
    }

    /**
     * Constructs and syncs FileModel metadata to Firebase Firestore cloud database.
     *
     * @param fileName    File display name.
     * @param localFile   Local File reference.
     * @param downloadUrl Cloudflare R2 download URL.
     * @param storageKey  Cloudflare R2 storage key.
     * @param fileSize    File size in bytes.
     * @param sourceUri   Source Uri for resolving MIME type.
     */
    private void persistCloudMetadata(String fileName, File localFile, String downloadUrl,
                                      String storageKey, long fileSize, Uri sourceUri) {
        if (localFile == null || !localFile.exists()) return;

        FileModel fileModel = new FileModel();
        fileModel.setSynced(true);
        fileModel.setFileName(fileName);
        fileModel.setLocalPath(localFile.getAbsolutePath());
        fileModel.setDownloadUrl(Objects.requireNonNullElse(downloadUrl, ""));
        fileModel.setStorageKey(storageKey);
        fileModel.setSizeBytes(fileSize);
        fileModel.setMimeType(requireContext().getContentResolver().getType(sourceUri));
        fileModel.setCategory(activeCategory);
        fileModel.setUpdatedAt(System.currentTimeMillis());

        // Save metadata record in Firestore
        firebaseSyncManager.syncMetadataToCloud(fileModel, new FirebaseSyncManager.SyncCallback() {
            @Override
            public void onSuccess() {
                if (!isAdded()) return;
                updateLastSyncTime(System.currentTimeMillis());
                updateSyncStatusDisplay();
                Toast.makeText(requireContext(),
                        "Document uploaded to '" + activeCategory + "' & synced successfully!", Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onError(Exception e) {
                if (!isAdded()) return;
                Toast.makeText(requireContext(), "File saved locally. Sync will retry later.", Toast.LENGTH_SHORT).show();
            }
        });
    }

    // ------------------------------------------------------------------
    // Sync Status & Timer Helpers
    // ------------------------------------------------------------------

    /**
     * Updates in-memory timestamp and persists last sync time to Shared Preferences.
     *
     * @param timestamp System time in milliseconds.
     */
    private void updateLastSyncTime(long timestamp) {
        lastSyncTimestamp = timestamp;
        syncFailed = false;
        if (getContext() != null) {
            requireContext().getSharedPreferences("sync_prefs", Context.MODE_PRIVATE)
                    .edit()
                    .putLong(PREF_SYNC_TIME, timestamp)
                    .apply();
        }
    }

    /**
     * Formats and updates the tvSyncStatus text view based on user auth status,
     * sync state, and time elapsed since last sync.
     */
    private void updateSyncStatusDisplay() {
        if (tvSyncStatus == null || !isAdded()) return;

        FirebaseUser currentUser = FirebaseAuth.getInstance().getCurrentUser();
        if (currentUser == null) {
            tvSyncStatus.setText(R.string.not_signed_in);
            stopSyncTimer();
            return;
        }

        if (isSyncing) {
            tvSyncStatus.setText("Syncing...");
            return;
        }

        if (syncFailed && lastSyncTimestamp == 0) {
            tvSyncStatus.setText(R.string.sync_error);
            return;
        }

        if (lastSyncTimestamp > 0) {
            String timeAgo = formatTimeAgo(lastSyncTimestamp);
            tvSyncStatus.setText("Cloud Synced • " + timeAgo);
        } else {
            tvSyncStatus.setText(getString(R.string.cloud_synced));
        }
    }

    /**
     * Formats elapsed timestamp into human-readable relative time string (e.g. "Updated 5m ago").
     *
     * @param timestamp System time in milliseconds.
     * @return Formatted time string.
     */
    private String formatTimeAgo(long timestamp) {
        long elapsedMs = System.currentTimeMillis() - timestamp;
        long seconds = Math.max(0, elapsedMs / 1000);
        if (seconds < 5) {
            return "Updated just now";
        } else if (seconds < 60) {
            return "Updated " + seconds + "s ago";
        } else if (seconds < 3600) {
            return "Updated " + (seconds / 60) + "m ago";
        } else if (seconds < 86400) {
            return "Updated " + (seconds / 3600) + "h ago";
        } else {
            return "Updated " + (seconds / 86400) + "d ago";
        }
    }

    /**
     * Schedules a recurring 1-second Handler task to refresh relative sync status text ("Xm ago").
     */
    private void startSyncTimer() {
        stopSyncTimer();
        syncTimerRunnable = new Runnable() {
            @Override
            public void run() {
                updateSyncStatusDisplay();
                if (isAdded() && FirebaseAuth.getInstance().getCurrentUser() != null) {
                    syncTimerHandler.postDelayed(this, 1000);
                }
            }
        };
        syncTimerHandler.post(syncTimerRunnable);
    }

    /**
     * Cancels scheduled sync status timer callbacks.
     */
    private void stopSyncTimer() {
        if (syncTimerRunnable != null) {
            syncTimerHandler.removeCallbacks(syncTimerRunnable);
            syncTimerRunnable = null;
        }
    }

    // ------------------------------------------------------------------
    // Content Resolver File Helpers
    // ------------------------------------------------------------------

    /**
     * Queries DISPLAY_NAME from ContentResolver for a content Uri, or falls back to URI path string.
     *
     * @param uri Content Uri.
     * @return Resolved file name string.
     */
    private String getFileNameFromUri(Uri uri) {
        String name = null;
        if ("content".equals(uri.getScheme())) {
            try (Cursor cursor = requireContext().getContentResolver().query(uri, null, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    int idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    if (idx != -1) {
                        name = cursor.getString(idx);
                    }
                }
            } catch (Exception e) {
                Log.e(TAG, "Error querying file name", e);
            }
        }
        if (name == null) {
            name = uri.getPath();
            if (name != null) {
                int cut = name.lastIndexOf('/');
                if (cut != -1) {
                    name = name.substring(cut + 1);
                }
            }
        }
        return Objects.requireNonNullElseGet(name, () -> "file_" + System.currentTimeMillis());
    }

    /**
     * Queries SIZE column from ContentResolver for a content Uri.
     *
     * @param uri Content Uri.
     * @return Size in bytes, or 0 if unavailable.
     */
    private long getFileSizeFromUri(Uri uri) {
        if ("content".equals(uri.getScheme())) {
            try (Cursor cursor = requireContext().getContentResolver().query(uri, null, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    int idx = cursor.getColumnIndex(OpenableColumns.SIZE);
                    if (idx != -1) {
                        return cursor.getLong(idx);
                    }
                }
            } catch (Exception e) {
                Log.e(TAG, "Error querying file size", e);
            }
        }
        return 0;
    }
}
