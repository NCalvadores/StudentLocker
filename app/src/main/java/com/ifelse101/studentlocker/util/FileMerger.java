package com.ifelse101.studentlocker.util;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.ifelse101.studentlocker.model.FileModel;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Utility class responsible for merging file records from cloud storage (Firebase Firestore)
 * and local device disk storage into a single unified list for UI display.
 */
public final class FileMerger {

    // Private constructor to prevent instantiation of utility class
    private FileMerger() { }

    /**
     * Merges a list of cloud files and a list of local disk files into a single, deduplicated List.
     * <p>
     * <b>What is {@code List<FileModel>}?</b><br>
     * A {@code List<FileModel>} is an ordered collection (dynamic list) of {@link FileModel} objects,
     * where each {@code FileModel} represents an individual file's metadata (name, category, size, local path, download URL).
     * </p>
     *
     * @param cloudFiles List of files fetched from Firebase Firestore cloud database (can be null if offline/not signed in).
     * @param localFiles List of files found in the app's local device storage folder.
     * @return A unified {@code List<FileModel>} containing all unique files with combined local and cloud properties.
     */
    public static List<FileModel> merge(@Nullable List<FileModel> cloudFiles,
                                        @NonNull List<FileModel> localFiles) {
        // Map to track unique files using a composite key ("category/filename") to prevent duplicates
        Map<String, FileModel> map = new LinkedHashMap<>();

        // Step 1: Add all cloud files to the map
        if (cloudFiles != null) {
            for (FileModel cloud : cloudFiles) {
                map.put(keyOf(cloud), cloud);
            }
        }

        // Step 2: Merge local disk files into the map
        for (FileModel local : localFiles) {
            String key = keyOf(local);
            FileModel existing = map.get(key);
            if (existing == null) {
                // File exists only locally -> add it to the merged list
                map.put(key, local);
            } else if (existing.getLocalPath() == null || existing.getLocalPath().isEmpty()) {
                // File exists in both cloud & local -> attach local disk path to cloud file record
                existing.setLocalPath(local.getLocalPath());
            }
        }

        // Step 3: Return map values as a clean List<FileModel> for RecyclerView display
        return new ArrayList<>(map.values());
    }

    /**
     * Generates a unique map lookup key based on normalized category name and file name
     * (e.g., "general/lecture_notes.pdf").
     *
     * @param file Target FileModel instance.
     * @return Unique lookup key string ("category/filename").
     */
    public static String keyOf(@NonNull FileModel file) {
        String category = FileModel.normalizeCategory(file.getCategory()).toLowerCase(Locale.ROOT);
        String name = file.getFileName() == null ? "" : file.getFileName().trim().toLowerCase(Locale.ROOT);
        return category + "/" + name;
    }
}
