package com.ifelse101.studentlocker.fragments.home;

import android.text.format.DateUtils;
import android.text.format.Formatter;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.ifelse101.studentlocker.R;
import com.ifelse101.studentlocker.model.FileModel;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * RecyclerView ListAdapter responsible for displaying recently uploaded or modified files
 * on the Home Fragment dashboard.
 */
public class RecentFileAdapter extends ListAdapter<FileModel, RecentFileAdapter.RecentViewHolder> {

    // ------------------------------------------------------------------
    // Constants & Interfaces
    // ------------------------------------------------------------------

    // Default title fallback when file name is null
    private static final String UNNAMED_FILE = "Unnamed File";
    // Separator string used for file detail text formatting
    private static final String DETAILS_SEPARATOR = " • ";

    /**
     * Callback interface for handling file item click events.
     */
    public interface OnFileClickListener {
        /**
         * Triggered when a recent file item is clicked to open/view.
         *
         * @param file Target FileModel object.
         */
        void onFileClick(FileModel file);
    }

    /**
     * DiffUtil callback for computing minimal updates between lists of FileModel items.
     */
    private static final DiffUtil.ItemCallback<FileModel> DIFF_CALLBACK =
            new DiffUtil.ItemCallback<FileModel>() {
                @Override
                public boolean areItemsTheSame(@NonNull FileModel oldItem, @NonNull FileModel newItem) {
                    return Objects.equals(oldItem.getFileId(), newItem.getFileId());
                }

                @Override
                public boolean areContentsTheSame(@NonNull FileModel oldItem, @NonNull FileModel newItem) {
                    return Objects.equals(oldItem.getFileName(), newItem.getFileName())
                            && Objects.equals(oldItem.getCategory(), newItem.getCategory())
                            && oldItem.getSizeBytes() == newItem.getSizeBytes()
                            && oldItem.getUpdatedAt() == newItem.getUpdatedAt()
                            && oldItem.isSynced() == newItem.isSynced();
                }
            };

    // Listener instance for click callbacks
    @Nullable
    private OnFileClickListener listener;

    /**
     * Constructor initializing ListAdapter with DiffUtil item callback.
     */
    public RecentFileAdapter() {
        super(DIFF_CALLBACK);
    }

    // ------------------------------------------------------------------
    // Listener & Data Mutators
    // ------------------------------------------------------------------

    /**
     * Sets the listener for file click events.
     *
     * @param listener Callback listener implementation.
     */
    public void setOnFileClickListener(@Nullable OnFileClickListener listener) {
        this.listener = listener;
    }

    /**
     * Updates the list of recent files displayed by the adapter.
     *
     * @param newFiles List of FileModel items to render.
     */
    public void setFiles(@Nullable List<FileModel> newFiles) {
        submitList(newFiles == null ? null : new ArrayList<>(newFiles));
    }

    // ------------------------------------------------------------------
    // RecyclerView Adapter Lifecycle Methods
    // ------------------------------------------------------------------

    /**
     * Inflates item_recent_file layout and creates a new RecentViewHolder.
     *
     * @param parent   Parent ViewGroup.
     * @param viewType View type integer.
     * @return New RecentViewHolder instance.
     */
    @NonNull
    @Override
    public RecentViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_recent_file, parent, false);
        return new RecentViewHolder(view);
    }

    /**
     * Binds file data at the specified position to the target ViewHolder.
     *
     * @param holder   Target RecentViewHolder.
     * @param position Position index in list.
     */
    @Override
    public void onBindViewHolder(@NonNull RecentViewHolder holder, int position) {
        holder.bind(getItem(position), listener);
    }

    // ------------------------------------------------------------------
    // ViewHolder Class
    // ------------------------------------------------------------------

    /**
     * ViewHolder for recent file item components.
     */
    static class RecentViewHolder extends RecyclerView.ViewHolder {
        private final TextView tvFileName;
        private final TextView tvFileDetails;

        /**
         * Binds view references from item_recent_file layout.
         *
         * @param itemView Root view of recent file item.
         */
        RecentViewHolder(@NonNull View itemView) {
            super(itemView);
            tvFileName = itemView.findViewById(R.id.tvFileName);
            tvFileDetails = itemView.findViewById(R.id.tvFileDetails);
        }

        /**
         * Binds FileModel properties to view widgets and formats detail string.
         *
         * @param file     Target FileModel object.
         * @param listener Callback listener for click handling.
         */
        void bind(FileModel file, @Nullable OnFileClickListener listener) {
            // Set file display name
            String name = file.getFileName();
            tvFileName.setText(name != null ? name : UNNAMED_FILE);

            // Determine sync status string indicator
            String syncStatus = file.isSynced() ? "Cloud Synced" : "Local Only";
            // Format human-readable file size (e.g., 2.5 MB)
            String sizeStr = Formatter.formatShortFileSize(itemView.getContext(), file.getSizeBytes());

            // Format relative time span string if timestamp exists
            String timeStr = "";
            if (file.getUpdatedAt() > 0) {
                CharSequence relativeTime = DateUtils.getRelativeTimeSpanString(
                        file.getUpdatedAt(),
                        System.currentTimeMillis(),
                        DateUtils.MINUTE_IN_MILLIS
                );
                timeStr = DETAILS_SEPARATOR + relativeTime;
            }

            // Combine sync status, size, and relative time into details text
            String details = syncStatus + DETAILS_SEPARATOR + sizeStr + timeStr;
            tvFileDetails.setText(details);

            // Set item click listener to launch file viewer action
            itemView.setOnClickListener(v -> {
                if (listener != null) {
                    listener.onFileClick(file);
                }
            });
        }
    }
}
