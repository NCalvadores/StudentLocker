package com.ifelse101.studentlocker.fragments.files;

import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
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

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.firestore.ListenerRegistration;
import com.ifelse101.studentlocker.R;
import com.ifelse101.studentlocker.data.cloud.FileUploadManager;
import com.ifelse101.studentlocker.data.cloud.FirebaseSyncManager;
import com.ifelse101.studentlocker.data.local.LocalFileManager;
import com.ifelse101.studentlocker.model.FileModel;
import com.ifelse101.studentlocker.util.FileOpenHelper;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Fragment responsible for displaying, managing, syncing, renaming, deleting,
 * and opening student locker files stored both locally and in the cloud.
 */
@SuppressWarnings({"TextBlockMigration", "ReassignedVariable", "FieldCanBeLocal"})
public class FilesFragment extends Fragment {

    // Logcat tag for debugging
    private static final String TAG = "FilesFragment";
    // MIME type wildcard for file picker Intent
    private static final String ANY_FILE_TYPE = "*/*";
    // Content URI scheme identifier
    private static final String CONTENT_SCHEME = "content";
    // Fallback file prefix when display name cannot be resolved
    private static final String DEFAULT_FILE_NAME = "file_";

    // UI elements
    private RecyclerView recyclerView;
    private View layoutEmptyState;
    private TextView tvEmptyState;
    private MaterialButton btnEmptyUpload;
    private MaterialButton btnSyncNow;

    // Adapters and data managers
    private FileAdapter fileAdapter;
    private LocalFileManager localFileManager;
    private FileUploadManager fileUploadManager;
    private FirebaseSyncManager firebaseSyncManager;
    private ListenerRegistration syncListener;

    // Currently selected file category filter
    private final String activeCategory = FileModel.DEFAULT_CATEGORY;

    /**
     * ActivityResultLauncher to handle file picker result and trigger local/cloud saving.
     */
    private final ActivityResultLauncher<String> filePickerLauncher = registerForActivityResult(
            new ActivityResultContracts.GetContent(),
            this::handleFileSelected
    );

    /**
     * Default constructor binding fragment to fragment_files.xml layout.
     */
    public FilesFragment() {
        super(R.layout.fragment_files);
    }

    // ------------------------------------------------------------------
    // Lifecycle Methods
    // ------------------------------------------------------------------

    /**
     * Initializes views, data managers, RecyclerView listeners, and starts realtime sync after view creation.
     *
     * @param view               The Root view of the fragment.
     * @param savedInstanceState Saved instance state bundle.
     */
    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        // Bind view references from XML layout
        bindViews(view);
        // Initialize file and cloud sync manager instances
        initManagers();
        // Setup RecyclerView adapter and action listeners
        setupRecyclerView();
        // Wire up button click listeners (upload and sync)
        setupButtons(view);
        // Begin listening for realtime cloud updates and load local files
        startRealtimeSync();
    }

    /**
     * Cleans up view references and detaches cloud sync listener to prevent memory leaks.
     */
    @Override
    public void onDestroyView() {
        super.onDestroyView();
        // Stop listening to Firestore updates
        stopRealtimeSync();
        // Clear view references to release memory
        recyclerView = null;
        layoutEmptyState = null;
        tvEmptyState = null;
        btnEmptyUpload = null;
        btnSyncNow = null;
    }

    /**
     * Finds and binds UI views from the layout hierarchy.
     *
     * @param view Root layout view.
     */
    private void bindViews(@NonNull View view) {
        recyclerView = view.findViewById(R.id.recyclerViewFiles);
        layoutEmptyState = view.findViewById(R.id.layoutEmptyState);
        tvEmptyState = view.findViewById(R.id.tvEmptyState);
        btnEmptyUpload = view.findViewById(R.id.btnEmptyUpload);
        btnSyncNow = view.findViewById(R.id.btnSyncNow);
    }

    /**
     * Instantiates local storage manager, Cloudflare R2 upload manager, and Firebase sync manager.
     */
    private void initManagers() {
        localFileManager = new LocalFileManager(requireContext());
        fileUploadManager = new FileUploadManager(requireContext());
        firebaseSyncManager = new FirebaseSyncManager();
    }

    /**
     * Configures the RecyclerView layout manager, adapter, and item action callbacks
     * (open, rename, delete, and manual sync).
     */
    private void setupRecyclerView() {
        fileAdapter = new FileAdapter();
        fileAdapter.setOnFileActionListener(new FileAdapter.OnFileActionListener() {
            /**
             * Handles click on a file item by opening it with external file viewer apps.
             */
            @Override
            public void onFileClick(FileModel file) {
                FileOpenHelper.open(FilesFragment.this, file);
            }

            /**
             * Handles click on rename option by prompting user with rename input dialog.
             */
            @Override
            public void onFileRename(FileModel file) {
                showRenameFileDialog(file);
            }

            /**
             * Handles click on delete option by prompting confirmation delete dialog.
             */
            @Override
            public void onFileDelete(FileModel file) {
                showDeleteFileDialog(file);
            }

            /**
             * Handles click on sync option to upload an unsynced local file to the cloud.
             */
            @Override
            public void onFileSync(FileModel file) {
                syncSingleFile(file);
            }
        });

        recyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
        recyclerView.setAdapter(fileAdapter);
    }

    /**
     * Attaches click handlers to FloatingActionButton and layout buttons.
     *
     * @param rootView Fragment's parent view.
     */
    private void setupButtons(@NonNull View rootView) {
        // Floating Action Button to launch file picker
        rootView.findViewById(R.id.fabUploadFile)
                .setOnClickListener(v -> filePickerLauncher.launch(ANY_FILE_TYPE));

        // Empty state upload button
        if (btnEmptyUpload != null) {
            btnEmptyUpload.setOnClickListener(v -> filePickerLauncher.launch(ANY_FILE_TYPE));
        }

        // Sync Now button
        if (btnSyncNow != null) {
            btnSyncNow.setOnClickListener(v -> syncAllEligibleFiles());
        }
    }

    // ------------------------------------------------------------------
    // Realtime Sync & Local Merging
    // ------------------------------------------------------------------

    /**
     * Loads local disk files and registers a listener for real-time Firestore changes.
     */
    private void startRealtimeSync() {
        // Load local disk files immediately
        loadAndMergeFiles(null);

        // Skip cloud listener if user is not logged in
        if (!isSignedIn()) {
            return;
        }

        // Listen for realtime cloud updates from Firestore
        syncListener = firebaseSyncManager.listenToCloudFiles(new FirebaseSyncManager.SyncListCallback() {
            @Override
            public void onSuccess(List<FileModel> files) {
                if (!isAdded()) return;
                loadAndMergeFiles(files);
            }

            @Override
            public void onError(Exception e) {
                if (!isAdded()) return;
                Log.e(TAG, "Error listening to cloud files", e);
                loadAndMergeFiles(null);
            }
        });
    }

    /**
     * Merges local file system records with Firestore cloud records and updates UI.
     *
     * @param cloudFiles List of files fetched from Firebase Firestore.
     */
    private void loadAndMergeFiles(@Nullable List<FileModel> cloudFiles) {
        List<FileModel> localFiles = localFileManager.getLocalFileModels();
        Map<String, FileModel> mergedMap = new LinkedHashMap<>();

        // Add cloud file records to map indexed by file name
        if (cloudFiles != null) {
            for (FileModel cloudFile : cloudFiles) {
                String key = cloudFile.getFileName();
                mergedMap.put(key, cloudFile);
            }
        }

        // Merge local disk files into map
        for (FileModel localFile : localFiles) {
            String key = localFile.getFileName();
            if (mergedMap.containsKey(key)) {
                FileModel existing = mergedMap.get(key);
                if (existing != null && (existing.getLocalPath() == null || existing.getLocalPath().isEmpty())) {
                    existing.setLocalPath(localFile.getLocalPath());
                }
            } else {
                mergedMap.put(key, localFile);
            }
        }

        // Render merged list in UI
        renderFiles(new ArrayList<>(mergedMap.values()));
    }

    /**
     * Unregisters the realtime cloud sync snapshot listener.
     */
    private void stopRealtimeSync() {
        if (syncListener == null) return;
        syncListener.remove();
        syncListener = null;
    }

    /**
     * Renders the given file list or shows empty state UI if list is empty.
     *
     * @param files List of FileModel items to display.
     */
    private void renderFiles(List<FileModel> files) {
        if (files == null || files.isEmpty()) {
            showEmptyState();
            return;
        }
        showFileList(files);
    }

    /**
     * Displays empty placeholder layout when no files exist.
     */
    private void showEmptyState() {
        if (recyclerView == null) return;
        if (layoutEmptyState != null) {
            layoutEmptyState.setVisibility(View.VISIBLE);
        } else if (tvEmptyState != null) {
            tvEmptyState.setText(R.string.no_files_found);
            tvEmptyState.setVisibility(View.VISIBLE);
        }
        recyclerView.setVisibility(View.GONE);
    }

    /**
     * Displays the RecyclerView and populates it with files.
     *
     * @param files List of files to display.
     */
    private void showFileList(List<FileModel> files) {
        if (recyclerView == null) return;
        if (layoutEmptyState != null) {
            layoutEmptyState.setVisibility(View.GONE);
        } else if (tvEmptyState != null) {
            tvEmptyState.setVisibility(View.GONE);
        }
        recyclerView.setVisibility(View.VISIBLE);
        fileAdapter.setFiles(files);
    }

    // ------------------------------------------------------------------
    // File Options: Save (Optional Sync), Rename, Delete, Sync All
    // ------------------------------------------------------------------

    /**
     * Processes the file selected from document picker, saves it locally,
     * and uploads to cloud if auto-sync preference is enabled.
     *
     * @param uri URI of selected document.
     */
    private void handleFileSelected(@Nullable Uri uri) {
        if (uri == null) return;

        // Parse URI metadata (name, size, MIME type, category)
        SelectedFile selectedFile = readSelectedFile(uri);

        // Copy file into app's private local storage directory
        File localCopy = localFileManager.saveFileLocally(selectedFile.uri, selectedFile.name, selectedFile.category);

        if (localCopy != null && localCopy.exists()) {
            // Read auto-sync preference setting
            boolean autoSync = PreferenceManager.getDefaultSharedPreferences(requireContext()).getBoolean("auto_sync", true);
            boolean isGeneral = selectedFile.category == null || selectedFile.category.trim().isEmpty() || FileModel.DEFAULT_CATEGORY.equalsIgnoreCase(selectedFile.category.trim());

            // If auto-sync is enabled, user signed in, and category is not General -> upload to cloud
            if (autoSync && isSignedIn() && !isGeneral) {
                FileModel model = localFileManager.toFileModel(localFileManager.getLockerDir(), localCopy);
                uploadSingleFileToCloud(model);
            } else if (!autoSync && isSignedIn() && !isGeneral) {
                showToast("Saved " + selectedFile.name + " locally. (Auto Cloud Sync is disabled)");
            } else {
                showToast("Saved " + selectedFile.name + " locally in '" + selectedFile.category + "'");
            }
        } else {
            showToast("Could not save file locally.");
        }

        // Refresh file list
        loadAndMergeFiles(null);
    }

    /**
     * Shows confirmation dialog to delete a file locally and from cloud Firestore/R2.
     *
     * @param file Target FileModel to delete.
     */
    private void showDeleteFileDialog(FileModel file) {
        String fileName = file.getFileName() != null ? file.getFileName() : "this file";

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Delete File")
                .setMessage("Are you sure you want to delete '" + fileName + "'?")
                .setPositiveButton("Delete", (dialog, which) -> {
                    // Delete local file from disk
                    if (file.getLocalPath() != null && !file.getLocalPath().isEmpty()) {
                        localFileManager.deleteLocalFileByPath(file.getLocalPath());
                    }
                    localFileManager.deleteLocalFile(fileName, file.getCategory());

                    // Delete cloud record if file exists in cloud
                    if (file.getFileId() != null && !file.getFileId().startsWith("local_")) {
                        firebaseSyncManager.deleteCloudMetadata(file.getFileId(), new FirebaseSyncManager.SyncCallback() {
                            @Override
                            public void onSuccess() {
                                if (!isAdded()) return;
                                showToast("File deleted.");
                                loadAndMergeFiles(null);
                            }

                            @Override
                            public void onError(Exception e) {
                                if (!isAdded()) return;
                                showToast("Local file deleted.");
                                loadAndMergeFiles(null);
                            }
                        });
                    } else {
                        showToast("File deleted.");
                        loadAndMergeFiles(null);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /**
     * Displays a dialog with an EditText to rename a file on disk and in cloud metadata.
     *
     * @param file Target FileModel to rename.
     */
    private void showRenameFileDialog(FileModel file) {
        String currentName = file.getFileName() != null ? file.getFileName() : "";

        EditText input = new EditText(requireContext());
        input.setText(currentName);
        if (!currentName.isEmpty()) {
            input.setSelection(currentName.length());
        }
        input.setPadding(32, 24, 32, 24);

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Rename File")
                .setView(input)
                .setPositiveButton("Rename", (dialog, which) -> {
                    String newName = input.getText().toString().trim();
                    if (newName.isEmpty() || newName.equals(currentName)) {
                        return;
                    }

                    // Rename file on local disk
                    if (file.getLocalPath() != null && !file.getLocalPath().isEmpty()) {
                        File renamedFile = localFileManager.renameLocalFile(file.getLocalPath(), newName, file.getCategory());
                        if (renamedFile != null) {
                            file.setLocalPath(renamedFile.getAbsolutePath());
                        }
                    }
                    file.setFileName(newName);
                    file.setUpdatedAt(System.currentTimeMillis());

                    // Update cloud metadata in Firestore if synced
                    if (file.getFileId() != null && !file.getFileId().startsWith("local_")) {
                        firebaseSyncManager.syncMetadataToCloud(file, new FirebaseSyncManager.SyncCallback() {
                            @Override
                            public void onSuccess() {
                                if (!isAdded()) return;
                                showToast("File renamed & synced.");
                                loadAndMergeFiles(null);
                            }

                            @Override
                            public void onError(Exception e) {
                                if (!isAdded()) return;
                                showToast("File renamed locally.");
                                loadAndMergeFiles(null);
                            }
                        });
                    } else {
                        showToast("File renamed to '" + newName + "'");
                        loadAndMergeFiles(null);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /**
     * Manually triggers cloud upload for a single local file.
     *
     * @param file Target FileModel to sync.
     */
    private void syncSingleFile(FileModel file) {
        if (!isSignedIn()) {
            showToast("Please sign in to sync files to the cloud.");
            return;
        }

        String cat = file.getCategory();
        boolean isGeneral = cat == null || cat.trim().isEmpty() || FileModel.DEFAULT_CATEGORY.equalsIgnoreCase(cat.trim());
        if (isGeneral) {
            showToast("Files in 'General' category stay local-only.");
            return;
        }

        if (file.isSynced()) {
            showToast("File is already synced.");
            return;
        }

        showToast("Uploading '" + file.getFileName() + "' to cloud...");
        uploadSingleFileToCloud(file);
    }

    /**
     * Compares local files against cloud database and uploads unsynced files.
     */
    private void syncAllEligibleFiles() {
        if (!isSignedIn()) {
            showToast("Please sign in to sync your files.");
            return;
        }

        showToast("Syncing cloud storage...");

        firebaseSyncManager.fetchCloudFiles(new FirebaseSyncManager.SyncListCallback() {
            @Override
            public void onSuccess(List<FileModel> cloudFiles) {
                if (!isAdded()) return;

                List<FileModel> localFiles = localFileManager.getLocalFileModels();
                int syncCount = 0;
                int generalCount = 0;

                for (FileModel localFile : localFiles) {
                    String cat = localFile.getCategory();
                    boolean isGeneral = cat == null || cat.trim().isEmpty() || FileModel.DEFAULT_CATEGORY.equalsIgnoreCase(cat.trim());

                    if (isGeneral) {
                        generalCount++;
                        continue;
                    }

                    boolean alreadySynced = false;
                    for (FileModel cloudFile : cloudFiles) {
                        if (cloudFile.getFileName() != null && cloudFile.getFileName().equalsIgnoreCase(localFile.getFileName())) {
                            alreadySynced = true;
                            break;
                        }
                    }

                    if (!alreadySynced) {
                        syncCount++;
                        uploadSingleFileToCloud(localFile);
                    }
                }

                loadAndMergeFiles(cloudFiles);

                if (syncCount > 0) {
                    showToast("Syncing " + syncCount + " files to cloud. (General files remain local)");
                } else if (generalCount > 0) {
                    showToast("Synced! (Files in 'General' category stay local)");
                } else {
                    showToast("All eligible files are up to date!");
                }
            }

            @Override
            public void onError(Exception e) {
                if (!isAdded()) return;
                showToast("Sync failed: " + e.getMessage());
            }
        });
    }

    /**
     * Performs upload of a local file to Cloudflare R2 bucket and persists metadata in Firestore.
     *
     * @param file Target FileModel to upload.
     */
    private void uploadSingleFileToCloud(FileModel file) {
        if (file.getLocalPath() == null || file.getLocalPath().isEmpty()) return;
        File localFile = new File(file.getLocalPath());
        if (!localFile.exists()) return;

        Uri uri = Uri.fromFile(localFile);
        fileUploadManager.uploadFile(uri, file.getFileName(), file.getCategory(), new FileUploadManager.UploadCallback() {
            @Override
            public void onProgress(double percent) { }

            @Override
            public void onSuccess(String downloadUrl) {
                if (!isAdded()) return;
                file.setDownloadUrl(downloadUrl);
                file.setSynced(true);
                file.setUpdatedAt(System.currentTimeMillis());

                // Save cloud file metadata record in Firestore
                firebaseSyncManager.syncMetadataToCloud(file, new FirebaseSyncManager.SyncCallback() {
                    @Override
                    public void onSuccess() {
                        if (!isAdded()) return;
                        showToast("Synced '" + file.getFileName() + "' to cloud.");
                        loadAndMergeFiles(null);
                    }

                    @Override
                    public void onError(Exception e) {
                        if (!isAdded()) return;
                        showToast("Metadata sync error: " + e.getMessage());
                    }
                });
            }

            @Override
            public void onError(Exception e) {
                if (!isAdded()) return;
                showToast("Upload failed for '" + file.getFileName() + "': " + e.getMessage());
            }
        });
    }

    /**
     * Reads URI properties into a SelectedFile value object.
     *
     * @param uri Document content Uri.
     * @return SelectedFile object populated with name, size, MIME type, and category.
     */
    private SelectedFile readSelectedFile(Uri uri) {
        return new SelectedFile(
                uri,
                getFileNameFromUri(uri),
                getFileSizeFromUri(uri),
                requireContext().getContentResolver().getType(uri),
                activeCategory
        );
    }

    // ------------------------------------------------------------------
    // Uri File Info Accessors
    // ------------------------------------------------------------------

    /**
     * Resolves display name for a Uri from ContentResolver query or fallback path.
     *
     * @param uri Target content Uri.
     * @return Resolved file name string.
     */
    private String getFileNameFromUri(Uri uri) {
        String displayName = queryDisplayName(uri);
        if (displayName != null) return displayName;

        String pathName = lastPathSegment(uri.getPath());
        return Objects.requireNonNullElseGet(pathName, () -> DEFAULT_FILE_NAME + System.currentTimeMillis());
    }

    /**
     * Queries DISPLAY_NAME column from ContentResolver.
     *
     * @param uri Content Uri.
     * @return Display name or null if unavailable.
     */
    @Nullable
    private String queryDisplayName(Uri uri) {
        if (!isContentUri(uri)) return null;

        try (Cursor cursor = queryOpenableColumns(uri)) {
            if (cursor == null || !cursor.moveToFirst()) return null;

            int columnIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
            return columnIndex != -1 ? cursor.getString(columnIndex) : null;
        } catch (Exception e) {
            Log.e(TAG, "Error querying file name", e);
            return null;
        }
    }

    /**
     * Queries SIZE column from ContentResolver.
     *
     * @param uri Content Uri.
     * @return File size in bytes or 0 if unavailable.
     */
    private long getFileSizeFromUri(Uri uri) {
        if (!isContentUri(uri)) return 0;

        try (Cursor cursor = queryOpenableColumns(uri)) {
            if (cursor == null || !cursor.moveToFirst()) return 0;

            int columnIndex = cursor.getColumnIndex(OpenableColumns.SIZE);
            return columnIndex != -1 ? cursor.getLong(columnIndex) : 0;
        } catch (Exception e) {
            Log.e(TAG, "Error querying file size", e);
            return 0;
        }
    }

    /**
     * Helper to execute query against ContentResolver for openable columns.
     *
     * @param uri Content Uri.
     * @return Cursor over content metadata.
     */
    @Nullable
    private Cursor queryOpenableColumns(Uri uri) {
        return requireContext().getContentResolver().query(uri, null, null, null, null);
    }

    /**
     * Checks if scheme of given Uri equals "content".
     *
     * @param uri Target Uri.
     * @return true if content scheme, false otherwise.
     */
    @SuppressWarnings("BooleanMethodIsAlwaysInverted")
    private boolean isContentUri(Uri uri) {
        return CONTENT_SCHEME.equals(uri.getScheme());
    }

    /**
     * Extracts last path segment from URI path string.
     *
     * @param path Full URI path string.
     * @return File name segment or original path if no slash present.
     */
    @Nullable
    private String lastPathSegment(@Nullable String path) {
        if (path == null) return null;
        int lastSlash = path.lastIndexOf('/');
        if (lastSlash < 0 || lastSlash == path.length() - 1) {
            return path;
        }
        return path.substring(lastSlash + 1);
    }

    // ------------------------------------------------------------------
    // Small Helpers
    // ------------------------------------------------------------------

    /**
     * Helper checking whether current user is signed in with Firebase Auth.
     *
     * @return true if logged in, false otherwise.
     */
    private boolean isSignedIn() {
        return FirebaseAuth.getInstance().getCurrentUser() != null;
    }

    /**
     * Displays a short Toast message on screen.
     *
     * @param message Text string to display.
     */
    private void showToast(String message) {
        Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show();
    }

    /**
     * Snapshot container of metadata about a user-selected file.
     */
    @SuppressWarnings("ClassCanBeRecord")
    private static final class SelectedFile {
        final Uri uri;
        final String name;
        final long sizeBytes;
        @Nullable final String mimeType;
        final String category;

        SelectedFile(Uri uri, String name, long sizeBytes, @Nullable String mimeType, String category) {
            this.uri = uri;
            this.name = name;
            this.sizeBytes = sizeBytes;
            this.mimeType = mimeType;
            this.category = category;
        }
    }
}
