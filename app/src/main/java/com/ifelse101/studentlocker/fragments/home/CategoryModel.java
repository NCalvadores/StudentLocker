package com.ifelse101.studentlocker.fragments.home;

import java.util.Objects;

/**
 * Data model representing a document category or folder on the home dashboard screen,
 * containing its name and total document count.
 */
public class CategoryModel {

    // Category or folder display name
    private final String name;
    // Total count of documents associated with this category
    private final int documentCount;

    /**
     * Constructs a new CategoryModel instance.
     *
     * @param name          Category or folder name.
     * @param documentCount Number of documents contained in this category.
     */
    public CategoryModel(String name, int documentCount) {
        this.name = name;
        this.documentCount = documentCount;
    }

    /**
     * Gets the category or folder name.
     *
     * @return Category name string.
     */
    public String getName() {
        return name;
    }

    /**
     * Gets the total document count in this category.
     *
     * @return Document count integer.
     */
    public int getDocumentCount() {
        return documentCount;
    }

    /**
     * Compares equality of two CategoryModel objects based on name and document count.
     *
     * @param o Object to compare with.
     * @return True if both objects have matching properties, false otherwise.
     */
    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        CategoryModel that = (CategoryModel) o;
        return documentCount == that.documentCount && Objects.equals(name, that.name);
    }

    /**
     * Generates hashcode based on name and document count fields.
     *
     * @return Hash code integer.
     */
    @Override
    public int hashCode() {
        return Objects.hash(name, documentCount);
    }
}
