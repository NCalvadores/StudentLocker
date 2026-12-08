package com.ifelse101.studentlocker.data.cloud;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.amazonaws.HttpMethod;
import com.amazonaws.auth.AWSCredentials;
import com.amazonaws.auth.BasicAWSCredentials;
import com.amazonaws.services.s3.AmazonS3Client;
import com.amazonaws.services.s3.S3ClientOptions;
import com.amazonaws.services.s3.model.GeneratePresignedUrlRequest;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.ifelse101.studentlocker.BuildConfig;
import com.ifelse101.studentlocker.model.FileModel;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Date;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Handles uploading local student locker files asynchronously directly to Cloudflare R2
 * (an S3-compatible cloud object storage) organized into user and category directories.
 * Path structure: 'StudentLocker/{userId}/{category}/{timestamp}_{fileName}'.
 */
@SuppressWarnings({"TextBlockMigration", "ReassignedVariable", "ForLoopReplaceableByWhile"})
public class FileUploadManager {

    // Logcat tag for debugging upload operations
    private static final String TAG = "FileUploadManager";

    // Cloudflare R2 Account ID read from BuildConfig / local.properties
    public static String R2_ACCOUNT_ID = BuildConfig.R2_ACCOUNT_ID;
    // Cloudflare R2 Access Key ID
    public static String R2_ACCESS_KEY_ID = BuildConfig.R2_ACCESS_KEY_ID;
    // Cloudflare R2 Secret Access Key
    public static String R2_SECRET_ACCESS_KEY = BuildConfig.R2_SECRET_ACCESS_KEY;
    // Cloudflare R2 Target Bucket Name
    public static String R2_BUCKET_NAME = BuildConfig.R2_BUCKET_NAME;

    /**
     * Optional public domain for direct file access.
     * If left blank, presigned S3 URLs valid for 7 days are automatically generated.
     */
    public static String R2_PUBLIC_DOMAIN = BuildConfig.R2_PUBLIC_DOMAIN;

    // Default MIME type fallback for unknown binary file streams
    private static final String DEFAULT_MIME_TYPE = "application/octet-stream";
    // Error message when attempting upload while unauthenticated
    private static final String NOT_SIGNED_IN_MESSAGE = "User must be signed in to upload files.";

    // Application context reference
    private final Context context;
    // Background single-thread executor Service for non-blocking network I/O
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    // Handler bound to the main UI thread for posting callback results
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    /**
     * Interface callback for reporting upload progress, successful completion, or failure.
     */
    public interface UploadCallback {
        /**
         * Called periodically to report upload progress percentage.
         *
         * @param percent Double value between 0.0 and 100.0 representing completion percentage.
         */
        @SuppressWarnings("unused")
        void onProgress(double percent);

        /**
         * Called on the main UI thread when upload completes successfully.
         *
         * @param downloadUrl Public or presigned HTTPS URL to retrieve the uploaded file.
         */
        void onSuccess(String downloadUrl, String storageKey);

        /**
         * Called on the main UI thread when the upload encounters an error.
         *
         * @param e Exception detailing the error cause.
         */
        void onError(Exception e);
    }

    /**
     * Constructs a FileUploadManager with the application context.
     *
     * @param context Application context used for ContentResolver operations.
     */
    public FileUploadManager(@NonNull Context context) {
        this.context = context.getApplicationContext();
    }

    /**
     * Uploads a file to the default 'General' category folder in Cloudflare R2 storage.
     *
     * @param fileUri  Local content Uri of the file to upload.
     * @param fileName Target name of the file.
     * @param callback Callback to receive upload outcome.
     */
    @SuppressWarnings("unused")
    public void uploadFile(@NonNull Uri fileUri, @NonNull String fileName, @NonNull UploadCallback callback) {
        uploadFile(fileUri, fileName, FileModel.DEFAULT_CATEGORY, callback);
    }

    /**
     * Uploads a file asynchronously to a specific user category folder in Cloudflare R2.
     *
     * @param fileUri  Local content Uri of the file.
     * @param fileName Display file name.
     * @param category Target folder category name (e.g., "Math", "General").
     * @param callback Callback to handle success/error on main thread.
     */
    public void uploadFile(@NonNull Uri fileUri, @NonNull String fileName,
                           @Nullable String category, @NonNull UploadCallback callback) {
        // Verify user is currently signed in
        FirebaseUser currentUser = FirebaseAuth.getInstance().getCurrentUser();
        if (currentUser == null) {
            callback.onError(new IllegalStateException(NOT_SIGNED_IN_MESSAGE));
            return;
        }

        String userId = currentUser.getUid();
        String targetCategory = normalizeCategory(category);

        // Execute network upload on background thread pool
        executor.execute(() -> {
            try {
                // Perform S3 presigned PUT URL generation and HTTP streaming upload to R2
                UploadResult result = runR2Upload(fileUri, fileName, targetCategory, userId);
                // Post success result to main thread
                mainHandler.post(() -> callback.onSuccess(result.downloadUrl, result.storageKey));
            } catch (Exception e) {
                Log.e(TAG, "Error uploading file to Cloudflare R2 bucket", e);
                // Post error result to main thread
                mainHandler.post(() -> callback.onError(e));
            }
        });
    }

    /**
     * Internal implementation of the Cloudflare R2 S3 direct upload workflow.
     *
     * @param fileUri  Source Uri.
     * @param fileName Target file name.
     * @param category Directory category.
     * @param userId   Firebase User UID.
     * @return Resolved download URL for the uploaded file.
     * @throws Exception If temporary file creation or network PUT request fails.
     */
    private UploadResult runR2Upload(Uri fileUri, String fileName, String category, String userId) throws Exception {
        // Log warning if credentials are still placeholder defaults
        if ("YOUR_CLOUDFLARE_ACCOUNT_ID".equals(R2_ACCOUNT_ID) || "YOUR_R2_ACCESS_KEY_ID".equals(R2_ACCESS_KEY_ID)) {
            Log.w(TAG, "Cloudflare R2 credentials are set to placeholder values. Please configure R2_ACCOUNT_ID, R2_ACCESS_KEY_ID, R2_SECRET_ACCESS_KEY, and R2_BUCKET_NAME.");
        }

        AmazonS3Client s3Client = createS3Client();

        String endpoint = "https://" + R2_ACCOUNT_ID + ".r2.cloudflarestorage.com";
        s3Client.setEndpoint(endpoint);

        // Enable Path-Style access required by Cloudflare R2 S3 API compatibility
        S3ClientOptions clientOptions = S3ClientOptions.builder()
                .setPathStyleAccess(true)
                .build();
        s3Client.setS3ClientOptions(clientOptions);

        // Build target object key path: StudentLocker/{userId}/{category}/{timestamp}_{fileName}
        String s3Key = "StudentLocker/" + userId + "/" + category + "/" + System.currentTimeMillis() + "_" + fileName;

        // Create temporary disk file from source Uri for byte streaming
        File tempFile = createTempFileFromUri(fileUri, fileName);
        String mimeType = resolveMimeType(fileUri);

        try {
            // Generate presigned PUT URL valid for 15 minutes for direct HTTP upload
            Date expiration = new Date(System.currentTimeMillis() + 15 * 60 * 1000);
            GeneratePresignedUrlRequest presignedPutRequest =
                    new GeneratePresignedUrlRequest(R2_BUCKET_NAME, s3Key)
                            .withMethod(HttpMethod.PUT)
                            .withExpiration(expiration);
            presignedPutRequest.setContentType(mimeType);

            String uploadUrl = s3Client.generatePresignedUrl(presignedPutRequest).toString();

            // Perform direct HTTP PUT streaming to Cloudflare R2 endpoint
            uploadFileToPresignedUrl(uploadUrl, tempFile, mimeType);

            // Resolve accessible download URL (public domain or presigned GET URL)
            String downloadUrl = resolveR2DownloadUrl(s3Client, s3Key);
            return new UploadResult(downloadUrl, s3Key);
        } finally {
            // Always clean up temporary upload file from disk
            if (tempFile.exists()) {
                boolean deleted = tempFile.delete();
                if (!deleted) {
                    Log.w(TAG, "Failed to delete temp file: " + tempFile.getAbsolutePath());
                }
            }
        }
    }

    /**
     * Executes direct HTTP PUT stream transfer to the S3 presigned URL.
     *
     * @param uploadUrl   Presigned S3 PUT URL.
     * @param file        Local temp file to upload.
     * @param contentType MIME type string.
     * @throws Exception If connection fails or server returns non-2xx HTTP code.
     */
    private void uploadFileToPresignedUrl(String uploadUrl, File file, String contentType) throws Exception {
        URL url = new URL(uploadUrl);
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        try {
            connection.setDoOutput(true);
            connection.setRequestMethod("PUT");
            connection.setRequestProperty("Content-Type", contentType);
            connection.setFixedLengthStreamingMode(file.length());

            // Stream file bytes over HTTP connection output stream
            try (OutputStream os = connection.getOutputStream();
                 FileInputStream fis = new FileInputStream(file)) {
                byte[] buffer = new byte[8192];
                int bytesRead = fis.read(buffer);
                if (bytesRead != -1) {
                    do {
                        os.write(buffer, 0, bytesRead);
                        bytesRead = fis.read(buffer);
                    } while (bytesRead != -1);
                }
                os.flush();
            }

            // Verify HTTP response status
            int responseCode = connection.getResponseCode();
            if (responseCode < 200 || responseCode >= 300) {
                String errorResponseBody = readErrorResponseBody(connection);
                Log.e(TAG, "R2 Upload failed with HTTP " + responseCode + ": " + errorResponseBody);
                throw new IOException("Cloudflare R2 upload failed (HTTP " + responseCode + "): " + errorResponseBody);
            }
            Log.d(TAG, "R2 Upload succeeded with HTTP " + responseCode);
        } finally {
            connection.disconnect();
        }
    }

    @SuppressWarnings("CharsetObjectCanBeUsed")
    private String readErrorResponseBody(HttpURLConnection connection) {
        try (InputStream es = connection.getErrorStream()) {
            if (es != null) {
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                byte[] buf = new byte[1024];
                for (int n = es.read(buf); n != -1; n = es.read(buf)) {
                    baos.write(buf, 0, n);
                }
                return baos.toString("UTF-8");
            }
        } catch (Exception ignored) { }
        return "";
    }

    /**
     * Resolves accessible download URL for an uploaded R2 file object.
     *
     * @param s3Client AmazonS3Client instance.
     * @param s3Key    Target S3 object key.
     * @return Public domain URL if configured, or 7-day presigned GET URL.
     */
    private String resolveR2DownloadUrl(AmazonS3Client s3Client, String s3Key) {
        // Return direct URL if custom public domain is configured
        if (R2_PUBLIC_DOMAIN != null && !R2_PUBLIC_DOMAIN.trim().isEmpty()
                && !R2_PUBLIC_DOMAIN.contains("r2.cloudflarestorage.com")) {
            String base = R2_PUBLIC_DOMAIN.trim();
            if (base.endsWith("/")) {
                base = base.substring(0, base.length() - 1);
            }
            return base + "/" + s3Key;
        }

        // Generate 7-day presigned GET URL fallback
        Date expiration = new Date();
        long expTimeMillis = expiration.getTime() + (7L * 24 * 60 * 60 * 1000);
        expiration.setTime(expTimeMillis);

        GeneratePresignedUrlRequest generatePresignedUrlRequest =
                new GeneratePresignedUrlRequest(R2_BUCKET_NAME, s3Key)
                        .withMethod(HttpMethod.GET)
                        .withExpiration(expiration);

        return s3Client.generatePresignedUrl(generatePresignedUrlRequest).toString();
    }

    /**
     * Copies Uri stream content into a temporary file in app's cache directory.
     *
     * @param uri      Source Content Uri.
     * @param fileName Target file name.
     * @return File object referencing the created temporary cache file.
     * @throws Exception If input stream cannot be read or file cannot be written.
     */
    private File createTempFileFromUri(Uri uri, String fileName) throws Exception {
        File tempFile = File.createTempFile("r2_upload_", "_" + fileName, context.getCacheDir());
        try (InputStream inputStream = openInputStream(uri);
             FileOutputStream outputStream = new FileOutputStream(tempFile)) {
            byte[] buffer = new byte[8192];
            for (int bytesRead = inputStream.read(buffer); bytesRead != -1; bytesRead = inputStream.read(buffer)) {
                outputStream.write(buffer, 0, bytesRead);
            }
            outputStream.flush();
        }
        return tempFile;
    }

    /**
     * Normalizes category string, returning default 'General' category if null or blank.
     *
     * @param category Input category string.
     * @return Sanitized category string.
     */
    private String normalizeCategory(@Nullable String category) {
        boolean isBlank = category == null || category.trim().isEmpty();
        return isBlank ? FileModel.DEFAULT_CATEGORY : category.trim();
    }

    /**
     * Opens an InputStream for the given Uri via ContentResolver.
     *
     * @param fileUri Target Content Uri.
     * @return Opened InputStream.
     * @throws Exception If ContentResolver returns null stream.
     */
    private InputStream openInputStream(Uri fileUri) throws Exception {
        InputStream inputStream = context.getContentResolver().openInputStream(fileUri);
        if (inputStream == null) {
            throw new IllegalArgumentException("Cannot open file stream for " + fileUri);
        }
        return inputStream;
    }

    /**
     * Resolves MIME type for a given Content Uri.
     *
     * @param fileUri Content Uri.
     * @return Resolved MIME type string or fallback application/octet-stream.
     */
    private String resolveMimeType(Uri fileUri) {
        String mimeType = context.getContentResolver().getType(fileUri);
        boolean isMissing = mimeType == null || mimeType.isEmpty();
        return isMissing ? DEFAULT_MIME_TYPE : mimeType;
    }

    private static final class UploadResult {
        final String downloadUrl;
        final String storageKey;
        UploadResult(String downloadUrl, String storageKey) {
            this.downloadUrl = downloadUrl;
            this.storageKey = storageKey;
        }
    }

    public interface DeleteCallback {
        void onSuccess();
        void onError(Exception e);
    }

    private AmazonS3Client createS3Client() {
        AWSCredentials credentials = new BasicAWSCredentials(R2_ACCESS_KEY_ID, R2_SECRET_ACCESS_KEY);
        AmazonS3Client s3Client = new AmazonS3Client(credentials);
        s3Client.setEndpoint("https://" + R2_ACCOUNT_ID + ".r2.cloudflarestorage.com");
        s3Client.setS3ClientOptions(S3ClientOptions.builder().setPathStyleAccess(true).build());
        return s3Client;
    }

    /** Deletes the object from R2. Files uploaded before this fix have no key, so there is nothing to delete. */
    public void deleteFile(@Nullable String storageKey, @NonNull DeleteCallback callback) {
        if (storageKey == null || storageKey.trim().isEmpty()) {
            callback.onSuccess();
            return;
        }
        executor.execute(() -> {
            try {
                createS3Client().deleteObject(R2_BUCKET_NAME, storageKey);
                mainHandler.post(callback::onSuccess);
            } catch (Exception e) {
                Log.e(TAG, "Error deleting object from R2", e);
                mainHandler.post(() -> callback.onError(e));
            }
        });
    }
}
