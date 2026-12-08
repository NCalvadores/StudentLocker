package com.ifelse101.studentlocker.util;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.ifelse101.studentlocker.model.FileModel;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Merges cloud and local file lists. Used by every fragment. */
public final class FileMerger {

    private FileMerger() { }

    public static List<FileModel> merge(@Nullable List<FileModel> cloudFiles,
                                        @NonNull List<FileModel> localFiles) {
        Map<String, FileModel> map = new LinkedHashMap<>();

        if (cloudFiles != null) {
            for (FileModel cloud : cloudFiles) {
                map.put(keyOf(cloud), cloud);
            }
        }

        for (FileModel local : localFiles) {
            String key = keyOf(local);
            FileModel existing = map.get(key);
            if (existing == null) {
                map.put(key, local);
            } else if (existing.getLocalPath() == null || existing.getLocalPath().isEmpty()) {
                existing.setLocalPath(local.getLocalPath());
            }
        }
        return new ArrayList<>(map.values());
    }

    /** Key = category + file name, so "Math/notes.pdf" and "Science/notes.pdf" no longer collide. */
    public static String keyOf(@NonNull FileModel file) {
        String category = FileModel.normalizeCategory(file.getCategory()).toLowerCase(Locale.ROOT);
        String name = file.getFileName() == null ? "" : file.getFileName().trim().toLowerCase(Locale.ROOT);
        return category + "/" + name;
    }
}