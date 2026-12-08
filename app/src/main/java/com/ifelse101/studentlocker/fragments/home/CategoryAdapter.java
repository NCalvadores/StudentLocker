package com.ifelse101.studentlocker.fragments.home;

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

import java.util.ArrayList;
import java.util.List;

/**
 * RecyclerView ListAdapter responsible for rendering document categories/folders
 * in a horizontal scrollable list on the Home Fragment dashboard.
 */
public class CategoryAdapter extends ListAdapter<CategoryModel, CategoryAdapter.CategoryViewHolder> {

    // ------------------------------------------------------------------
    // Interfaces & Callback Definitions
    // ------------------------------------------------------------------

    /**
     * Callback interface for handling category click events.
     */
    public interface OnCategoryClickListener {
        /**
         * Triggered when a category card is clicked.
         *
         * @param category The selected CategoryModel instance.
         */
        void onCategoryClick(CategoryModel category);
    }

    /**
     * DiffUtil callback for efficiently calculating updates between category lists.
     */
    private static final DiffUtil.ItemCallback<CategoryModel> DIFF_CALLBACK =
            new DiffUtil.ItemCallback<CategoryModel>() {
                @Override
                public boolean areItemsTheSame(@NonNull CategoryModel oldItem, @NonNull CategoryModel newItem) {
                    return oldItem.getName().equalsIgnoreCase(newItem.getName());
                }

                @Override
                public boolean areContentsTheSame(@NonNull CategoryModel oldItem, @NonNull CategoryModel newItem) {
                    return oldItem.equals(newItem);
                }
            };

    // Listener instance for category item click callbacks
    @Nullable
    private OnCategoryClickListener listener;

    /**
     * Constructor initializing ListAdapter with DiffUtil item callback.
     */
    public CategoryAdapter() {
        super(DIFF_CALLBACK);
    }

    // ------------------------------------------------------------------
    // Listener & Data Mutators
    // ------------------------------------------------------------------

    /**
     * Sets the click listener for category item clicks.
     *
     * @param listener Callback listener implementation.
     */
    public void setOnCategoryClickListener(@Nullable OnCategoryClickListener listener) {
        this.listener = listener;
    }

    /**
     * Updates the current list of categories rendered by the adapter.
     *
     * @param categories List of CategoryModel items to display.
     */
    public void setCategories(@Nullable List<CategoryModel> categories) {
        submitList(categories == null ? null : new ArrayList<>(categories));
    }

    // ------------------------------------------------------------------
    // RecyclerView Adapter Lifecycle Methods
    // ------------------------------------------------------------------

    /**
     * Inflates item_category layout and creates a new CategoryViewHolder instance.
     *
     * @param parent   Parent ViewGroup.
     * @param viewType View type integer.
     * @return New CategoryViewHolder instance.
     */
    @NonNull
    @Override
    public CategoryViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_category, parent, false);
        return new CategoryViewHolder(view);
    }

    /**
     * Binds category data at specified position to the ViewHolder.
     *
     * @param holder   Target CategoryViewHolder.
     * @param position Data position in list.
     */
    @Override
    public void onBindViewHolder(@NonNull CategoryViewHolder holder, int position) {
        holder.bind(getItem(position), listener);
    }

    // ------------------------------------------------------------------
    // ViewHolder Class
    // ------------------------------------------------------------------

    /**
     * ViewHolder for category item view components.
     */
    static class CategoryViewHolder extends RecyclerView.ViewHolder {
        private final TextView tvCategoryName;
        private final TextView tvCategoryDocCount;

        /**
         * Binds view references from item_category XML layout.
         *
         * @param itemView Root view of category item.
         */
        CategoryViewHolder(@NonNull View itemView) {
            super(itemView);
            tvCategoryName = itemView.findViewById(R.id.tvCategoryName);
            tvCategoryDocCount = itemView.findViewById(R.id.tvCategoryDocCount);
        }

        /**
         * Binds CategoryModel data to view elements and attaches click listener.
         *
         * @param category Target CategoryModel object.
         * @param listener Click listener callback.
         */
        void bind(CategoryModel category, @Nullable OnCategoryClickListener listener) {
            // Set category title text
            tvCategoryName.setText(category.getName());

            // Format document count string (pluralization handling)
            int count = category.getDocumentCount();
            String countText = count + (count == 1 ? " document" : " documents");
            tvCategoryDocCount.setText(countText);

            // Set item click listener to trigger selection callback
            itemView.setOnClickListener(v -> {
                if (listener != null) {
                    listener.onCategoryClick(category);
                }
            });
        }
    }
}
