package com.ifelse101.studentlocker.data.local;

import android.content.Context;
import android.net.Uri;
import android.util.Log;
import android.webkit.MimeTypeMap;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.ifelse101.studentlocker.model.FileModel;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Handles offline / local storage management for student locker files and folders.
 */
@SuppressWarnings({"TextBlockMigration", "ReassignedVariable", "IfCanBeSwitch", "ClassCanBeRecord", "UnusedReturnValue", "unused", "WhileLoopReplaceableByDoWhile"})
public class LocalFileManager {

    private static final String TAG = "LocalFileManager";
    private static final String LOCKER_DIR_NAME = "locker_files";
    private static final int COPY_BUFFER_SIZE = 8192;
    private static final String FALLBACK_FILE_NAME_PREFIX = "downloaded_file_";

    private final Context context;

    public LocalFileManager(@NonNull Context context) {
        this.context = context.getApplicationContext();
    }

    @NonNull
    public File getLockerDir() {
        File lockerDir = new File(context.getFilesDir(), LOCKER_DIR_NAME);
        ensureDirectoryExists(lockerDir, "local locker directory");
        return lockerDir;
    }

    @NonNull
    public File createLocalFolder(@NonNull String folderName) {
        String sanitizedName = sanitizeName(folderName);
        if (sanitizedName.isEmpty()) {
            return getLockerDir();
        }

        File folderDir = new File(getLockerDir(), sanitizedName);
        ensureDirectoryExists(folderDir, "local folder directory: " + sanitizedName);
        return folderDir;
    }

    @NonNull
    public List<String> getLocalFolderNames() {
        File[] subDirs = getLockerDir().listFiles(File::isDirectory);
        if (subDirs == null) return new ArrayList<>();

        List<String> names = new ArrayList<>();
        for (File dir : subDirs) {
            names.add(dir.getName());
        }
        return names;
    }

    @Nullable
    public File saveFileLocally(@NonNull Uri sourceUri, @NonNull String fileName) {
        return saveFileLocally(sourceUri, fileName, null);
    }

    @Nullable
    public File saveFileLocally(@NonNull Uri sourceUri, @NonNull String fileName, @Nullable String folderName) {
        String sanitizedFileName = sanitizeName(fileName);
        if (sanitizedFileName.isEmpty()) {
            sanitizedFileName = FALLBACK_FILE_NAME_PREFIX + System.currentTimeMillis();
        }

        File parentDir = (folderName != null && !folderName.trim().isEmpty())
                ? createLocalFolder(folderName)
                : getLockerDir();

        File targetFile = getUniqueTargetFile(parentDir, sanitizedFileName);

        try (InputStream inputStream = context.getContentResolver().openInputStream(sourceUri)) {
            if (inputStream == null) return null;

            copyToFile(inputStream, targetFile);
            return targetFile;
        } catch (Exception e) {
            Log.e(TAG, "Error saving file locally: " + sanitizedFileName, e);
            if (targetFile.exists() && !targetFile.delete()) {
                Log.w(TAG, "Failed to delete incomplete file: " + targetFile.getAbsolutePath());
            }
            return null;
        }
    }

    @NonNull
    public List<File> getLocalFiles() {
        List<File> result = new ArrayList<>();
        collectFilesRecursively(getLockerDir(), result);
        return result;
    }

    /**
     * Converts all local files on disk into FileModel objects for UI display.
     */
    @NonNull
    public List<FileModel> getLocalFileModels() {
        List<FileModel> models = new ArrayList<>();
        File lockerDir = getLockerDir();
        collectFileModelsRecursively(lockerDir, lockerDir, models);
        return models;
    }

    private void collectFileModelsRecursively(File baseDir, File currentDir, List<FileModel> models) {
        File[] files = currentDir.listFiles();
        if (files == null) return;

        for (File file : files) {
            if (file.isFile()) {
                models.add(toFileModel(baseDir, file));
            } else if (file.isDirectory()) {
                collectFileModelsRecursively(baseDir, file, models);
            }
        }
    }

    @NonNull
    public FileModel toFileModel(File baseDir, File file) {
        String category = FileModel.DEFAULT_CATEGORY;
        File parent = file.getParentFile();
        if (parent != null && !Objects.equals(parent, baseDir)) {
            category = parent.getName();
        }

        String mimeType = resolveMimeType(file.getName());

        FileModel model = new FileModel();
        model.setFileId("local_" + Math.abs(file.getAbsolutePath().hashCode()));
        model.setFileName(file.getName());
        model.setLocalPath(file.getAbsolutePath());
        model.setDownloadUrl("");
        model.setSizeBytes(file.length());
        model.setMimeType(mimeType);
        model.setUpdatedAt(file.lastModified());
        model.setSynced(false);
        model.setCategory(category);
        return model;
    }

    private String resolveMimeType(String fileName) {
        int dotIndex = fileName.lastIndexOf('.');
        if (dotIndex >= 0 && dotIndex < fileName.length() - 1) {
            String ext = fileName.substring(dotIndex + 1).toLowerCase();
            String mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
            if (mime != null) return mime;
        }
        return "application/octet-stream";
    }

    private void collectFilesRecursively(File directory, List<File> resultList) {
        File[] files = directory.listFiles();
        if (files == null) return;

        for (File file : files) {
            if (file.isFile()) {
                resultList.add(file);
            } else if (file.isDirectory()) {
                collectFilesRecursively(file, resultList);
            }
        }
    }

    /**
     * Deletes a local file by exact absolute path.
     */
    public boolean deleteLocalFileByPath(@NonNull String localPath) {
        if (localPath.trim().isEmpty()) return false;
        File file = new File(localPath);
        return file.exists() && file.delete();
    }

    /**
     * Renames a local file on disk and returns the renamed File if successful.
     */
    @Nullable
    public File renameLocalFile(@NonNull String currentPath, @NonNull String newFileName, @Nullable String category) {
        String sanitizedNewName = sanitizeName(newFileName);
        if (sanitizedNewName.isEmpty()) return null;

        File oldFile = new File(currentPath);
        File parentDir;
        if (oldFile.exists() && oldFile.getParentFile() != null) {
            parentDir = oldFile.getParentFile();
        } else {
            parentDir = (category != null && !category.trim().isEmpty())
                    ? new File(getLockerDir(), sanitizeName(category))
                    : getLockerDir();
        }

        if (!sanitizedNewName.contains(".") && oldFile.getName().contains(".")) {
            String oldName = oldFile.getName();
            String ext = oldName.substring(oldName.lastIndexOf('.'));
            sanitizedNewName += ext;
        }

        File targetFile = new File(parentDir, sanitizedNewName);
        if (oldFile.exists()) {
            boolean renamed = oldFile.renameTo(targetFile);
            if (renamed) return targetFile;
        }
        return null;
    }

    /**
     * Deletes a local offline file by name within a specific folder/category.
     */
    public boolean deleteLocalFile(@NonNull String fileName, @Nullable String category) {
        File parentDir = (category != null && !category.trim().isEmpty())
                ? new File(getLockerDir(), sanitizeName(category))
                : getLockerDir();

        File target = new File(parentDir, sanitizeName(fileName));
        if (target.exists()) return target.delete();

        return false;
    }

    public boolean deleteLocalFolder(@NonNull String folderName) {
        String sanitizedFolder = sanitizeName(folderName);
        File folder = new File(getLockerDir(), sanitizedFolder);
        if (!folder.exists()) return false;
        deleteContentsRecursively(folder);
        return folder.delete();
    }

    /**
     * Clears all local files and subdirectories stored in the locker directory.
     * @return true if successful or directory did not exist.
     */
    public boolean clearAllLocalFiles() {
        File lockerDir = getLockerDir();
        if (!lockerDir.exists()) return true;
        deleteContentsRecursively(lockerDir);
        return true;
    }

    /**
     * Renames a local directory under the locker folder.
     */
    public boolean renameLocalFolder(@NonNull String oldFolderName, @NonNull String newFolderName) {
        String sanitizedOld = sanitizeName(oldFolderName);
        String sanitizedNew = sanitizeName(newFolderName);
        if (sanitizedOld.isEmpty() || sanitizedNew.isEmpty() || sanitizedOld.equalsIgnoreCase(sanitizedNew)) {
            return false;
        }

        File oldFolder = new File(getLockerDir(), sanitizedOld);
        File newFolder = new File(getLockerDir(), sanitizedNew);
        if (oldFolder.exists()) {
            return oldFolder.renameTo(newFolder);
        }
        return false;
    }

    public boolean isFileAvailableOffline(@NonNull String localPath) {
        if (localPath.trim().isEmpty()) return false;
        File file = new File(localPath);
        return file.exists() && file.length() > 0;
    }

    private void ensureDirectoryExists(File directory, String description) {
        if (directory.isDirectory()) return;
        boolean created = directory.mkdirs();
        if (!created) {
            Log.w(TAG, "Failed to create " + description + ": " + directory.getAbsolutePath());
        }
    }

    private void deleteContentsRecursively(File directory) {
        File[] children = directory.listFiles();
        if (children == null) return;

        for (File child : children) {
            if (child.isDirectory()) {
                deleteContentsRecursively(child);
            }
            boolean deleted = child.delete();
            if (!deleted) {
                Log.w(TAG, "Failed to delete file: " + child.getAbsolutePath());
            }
        }
    }

    /**
     * Sanitizes input strings against path traversal vulnerabilities.
     */
    @SuppressWarnings("ConstantConditions")
    private String sanitizeName(@NonNull String input) {
        if (input == null) return "";
        String clean = input.trim().replaceAll("[\\\\/:*?\"<>|]", "_");
        return new File(clean).getName();
    }

    /**
     * Prevents overwriting files with identical names by appending numbers.
     */
    private File getUniqueTargetFile(File parentDir, String fileName) {
        File file = new File(parentDir, fileName);
        if (!file.exists()) return file;

        String nameWithoutExt = fileName;
        String ext = "";
        int dotIndex = fileName.lastIndexOf('.');
        if (dotIndex > 0) {
            nameWithoutExt = fileName.substring(0, dotIndex);
            ext = fileName.substring(dotIndex);
        }

        int count = 1;
        do {
            file = new File(parentDir, nameWithoutExt + " (" + count + ")" + ext);
            count++;
        } while (file.exists());
        return file;
    }

    private void copyToFile(InputStream source, File target) throws IOException {
        try (FileOutputStream output = new FileOutputStream(target)) {
            byte[] buffer = new byte[COPY_BUFFER_SIZE];
            int bytesRead = source.read(buffer);
            if (bytesRead != -1) {
                do {
                    output.write(buffer, 0, bytesRead);
                    bytesRead = source.read(buffer);
                } while (bytesRead != -1);
            }
            output.flush();
        }
    }
}
