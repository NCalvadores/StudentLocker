package com.ifelse101.studentlocker.fragments.search;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.textfield.TextInputEditText;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.firestore.ListenerRegistration;

import com.ifelse101.studentlocker.R;
import com.ifelse101.studentlocker.data.local.LocalFileManager;
import com.ifelse101.studentlocker.fragments.files.FileAdapter;
import com.ifelse101.studentlocker.model.FileModel;
import com.ifelse101.studentlocker.data.cloud.FirebaseSyncManager;
import com.ifelse101.studentlocker.util.FileMerger;
import com.ifelse101.studentlocker.util.FileOpenHelper;

import java.util.ArrayList;
import java.util.List;

/**
 * Fragment responsible for searching and filtering local and cloud student locker files
 * by document name or category in real-time as the user types in the search input field.
 */
public class SearchFragment extends Fragment {

    // ------------------------------------------------------------------
    // Fields & Dependencies
    // ------------------------------------------------------------------

    // UI View References
    private TextInputEditText etSearchQuery;
    private RecyclerView rvSearchResults;
    private TextView tvEmptySearchResults;

    // Adapters and Data Managers
    private FileAdapter fileAdapter;
    private LocalFileManager localFileManager;
    private FirebaseSyncManager firebaseSyncManager;
    private ListenerRegistration syncListener;

    // Cached combined list of all local and cloud files
    private final List<FileModel> allFiles = new ArrayList<>();

    /**
     * Default constructor binding SearchFragment to layout fragment_search.xml.
     */
    public SearchFragment() {
        super(R.layout.fragment_search);
    }

    // ------------------------------------------------------------------
    // Lifecycle Methods
    // ------------------------------------------------------------------

    /**
     * Called immediately after view inflation. Binds views, configures RecyclerView,
     * attaches text change search listener, and starts real-time cloud/local file sync.
     *
     * @param view               Root layout view.
     * @param savedInstanceState Saved instance state bundle.
     */
    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        // Bind view references from XML layout
        etSearchQuery = view.findViewById(R.id.etSearchQuery);
        rvSearchResults = view.findViewById(R.id.rvSearchResults);
        tvEmptySearchResults = view.findViewById(R.id.tvEmptySearchResults);

        // Instantiate local storage manager and Firebase sync manager
        localFileManager = new LocalFileManager(requireContext());
        firebaseSyncManager = new FirebaseSyncManager();

        // Setup RecyclerView adapter and set file item click listener to open files
        fileAdapter = new FileAdapter();
        fileAdapter.setOnFileClickListener(file -> FileOpenHelper.open(this, file));

        rvSearchResults.setLayoutManager(new LinearLayoutManager(requireContext()));
        rvSearchResults.setAdapter(fileAdapter);

        // Attach TextWatcher to search query EditText for dynamic live filtering
        etSearchQuery.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            /**
             * Triggers search filtering every time user modifies text input.
             */
            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                filterFiles(s != null ? s.toString() : "");
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });

        // Begin listening for real-time cloud file sync updates and load local files
        startRealtimeSync();
    }

    /**
     * Detaches real-time cloud sync snapshot listener and clears view references
     * to prevent memory leaks when the fragment view is destroyed.
     */
    @Override
    public void onDestroyView() {
        super.onDestroyView();

        // Unregister Firestore realtime snapshot listener
        if (syncListener != null) {
            syncListener.remove();
            syncListener = null;
        }

        // Release UI view references to allow garbage collection
        etSearchQuery = null;
        rvSearchResults = null;
        tvEmptySearchResults = null;
    }

    // ------------------------------------------------------------------
    // Realtime Sync & Data Merging
    // ------------------------------------------------------------------

    /**
     * Loads local disk files and registers a real-time listener for Firestore cloud changes.
     */
    private void startRealtimeSync() {
        // Immediately load and render local disk files
        loadAndMergeFiles(null);

        // Skip cloud sync listener if user is not authenticated
        if (FirebaseAuth.getInstance().getCurrentUser() == null) {
            return;
        }

        // Register Firestore realtime cloud snapshot listener
        syncListener = firebaseSyncManager.listenToCloudFiles(new FirebaseSyncManager.SyncListCallback() {
            @Override
            public void onSuccess(List<FileModel> files) {
                if (!isAdded()) return;
                loadAndMergeFiles(files);
            }

            @Override
            public void onError(Exception e) {
                if (!isAdded()) return;
                loadAndMergeFiles(null);
            }
        });
    }

    /**
     * Merges cloud Firestore files with local file system records and re-applies current search query.
     *
     * @param cloudFiles List of FileModel items retrieved from Firestore cloud.
     */
    private void loadAndMergeFiles(@Nullable List<FileModel> cloudFiles) {
        allFiles.clear();
        allFiles.addAll(FileMerger.merge(cloudFiles, localFileManager.getLocalFileModels()));

        // Re-apply current search filter string on updated file list
        String currentQuery = etSearchQuery.getText() != null ? etSearchQuery.getText().toString() : "";
        filterFiles(currentQuery);
    }

    // ------------------------------------------------------------------
    // Search Filtering & UI State
    // ------------------------------------------------------------------

    /**
     * Filters the combined file list matching file display name or category against query string.
     *
     * @param query Search query text typed by user.
     */
    private void filterFiles(String query) {
        String trimmed = query.trim().toLowerCase();

        // If search query is empty, show all available files or empty state if no files exist
        if (trimmed.isEmpty()) {
            fileAdapter.setFiles(allFiles);
            if (allFiles.isEmpty()) {
                showEmptyState("No files found.");
            } else {
                tvEmptySearchResults.setVisibility(View.GONE);
                rvSearchResults.setVisibility(View.VISIBLE);
            }
            return;
        }

        // Iterate through all files and match search query against name and category
        List<FileModel> filtered = new ArrayList<>();
        for (FileModel file : allFiles) {
            String name = file.getFileName() != null ? file.getFileName().toLowerCase() : "";
            String category = file.getCategory() != null ? file.getCategory().toLowerCase() : "";
            if (name.contains(trimmed) || category.contains(trimmed)) {
                filtered.add(file);
            }
        }

        // Display filtered results or empty state if no matching documents found
        if (filtered.isEmpty()) {
            showEmptyState("No matching documents found for '" + query + "'");
        } else {
            tvEmptySearchResults.setVisibility(View.GONE);
            rvSearchResults.setVisibility(View.VISIBLE);
            fileAdapter.setFiles(filtered);
        }
    }

    /**
     * Displays empty placeholder message when no matching files exist.
     *
     * @param message Text message to show user.
     */
    private void showEmptyState(String message) {
        tvEmptySearchResults.setText(message);
        tvEmptySearchResults.setVisibility(View.VISIBLE);
        rvSearchResults.setVisibility(View.GONE);
    }
}
