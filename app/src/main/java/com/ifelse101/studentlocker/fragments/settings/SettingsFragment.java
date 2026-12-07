package com.ifelse101.studentlocker.fragments.settings;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.text.format.Formatter;
import android.util.Log;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.core.content.ContextCompat;
import androidx.credentials.ClearCredentialStateRequest;
import androidx.credentials.Credential;
import androidx.credentials.CredentialManager;
import androidx.credentials.CredentialManagerCallback;
import androidx.credentials.CustomCredential;
import androidx.credentials.GetCredentialRequest;
import androidx.credentials.GetCredentialResponse;
import androidx.credentials.exceptions.ClearCredentialException;
import androidx.credentials.exceptions.GetCredentialCancellationException;
import androidx.credentials.exceptions.GetCredentialException;
import androidx.fragment.app.Fragment;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.SwitchPreferenceCompat;

import com.bumptech.glide.Glide;
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption;
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.imageview.ShapeableImageView;
import com.google.firebase.auth.AuthCredential;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.auth.GoogleAuthProvider;
import com.ifelse101.studentlocker.R;
import com.ifelse101.studentlocker.data.local.LocalFileManager;

import java.io.File;
import java.util.Objects;

/**
 * Fragment responsible for user account authentication (Google Sign-In / Firebase Auth),
 * profile header display, user session restoration, and displaying the Preferences list
 * defined in preferences.xml (theme, auto-sync, clear cache, about).
 */
@SuppressWarnings({"TextBlockMigration", "ReassignedVariable"})
public class SettingsFragment extends Fragment {

    // Logcat debugging tag
    @SuppressWarnings("TextBlockMigration")
    private static final String TAG = "SignIn";
    // Shared preference file name for tracking user session
    private static final String PREF_USER_SESSION = "user_session_prefs";
    // Preference key storing the last signed-in user's UID
    private static final String KEY_LAST_USER_ID = "last_signed_in_user_id";

    // Android Credential Manager instance for Google Sign-In
    private CredentialManager credentialManager;
    // UI components for user profile display
    private ShapeableImageView imgAvatar;
    private TextView tvName;
    private TextView tvEmail;
    private MaterialButton btnAuth;

    // Authentication state flags
    private boolean isSignedIn = false;
    private boolean isSigningIn = false;

    /**
     * Default constructor associating fragment with fragment_settings.xml layout.
     */
    public SettingsFragment() {
        super(R.layout.fragment_settings);
    }

    /**
     * Called when the fragment's view hierarchy has been created.
     * Binds view references, instantiates CredentialManager, loads preference list fragment,
     * sets button click listener, and restores saved user login session.
     *
     * @param view               The Root layout view.
     * @param savedInstanceState Saved state bundle.
     */
    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        // Bind profile UI elements
        imgAvatar = view.findViewById(R.id.imgAvatar);
        tvName = view.findViewById(R.id.tvName);
        tvEmail = view.findViewById(R.id.tvEmail);
        btnAuth = view.findViewById(R.id.btnAuth);

        // Instantiate CredentialManager for modern Google Sign-In flow
        credentialManager = CredentialManager.create(requireContext());

        // Embed child PreferenceFragmentCompat containing preferences.xml list
        loadPreferenceList();

        // Set click handler for Sign In / Sign Out button
        btnAuth.setOnClickListener(v -> onAuthButtonClicked());

        // Restore active Firebase user session if logged in
        restoreSession();
    }

    /**
     * Cleans up view references when fragment's view is destroyed to avoid memory leaks.
     */
    @Override
    public void onDestroyView() {
        super.onDestroyView();
        imgAvatar = null;
        tvName = null;
        tvEmail = null;
        btnAuth = null;
    }

    /**
     * Helper checking if fragment is currently attached and its root view exists.
     *
     * @return true if safe to touch UI elements, false otherwise.
     */
    @SuppressWarnings("BooleanMethodIsAlwaysInverted")
    private boolean isUiAlive() {
        return isAdded() && getView() != null;
    }

    /**
     * Updates authentication in-progress state flag and enables/disables the auth button.
     *
     * @param signingIn true if sign-in operation is running, false otherwise.
     */
    private void setSigningIn(boolean signingIn) {
        isSigningIn = signingIn;
        if (btnAuth != null) {
            btnAuth.setEnabled(!signingIn);
        }
    }

    /**
     * Embeds SettingsPreferencesFragment into the settingsContainer FrameLayout if not already present.
     */
    private void loadPreferenceList() {
        if (getChildFragmentManager().findFragmentById(R.id.settingsContainer) == null) {
            getChildFragmentManager()
                    .beginTransaction()
                    .replace(R.id.settingsContainer, new SettingsPreferencesFragment())
                    .commit();
        }
    }

    /**
     * Checks Firebase Auth for an active session and populates profile header details.
     */
    private void restoreSession() {
        FirebaseUser current = FirebaseAuth.getInstance().getCurrentUser();
        if (current != null) {
            // User is signed in -> render user name, email, avatar
            showUser(current.getDisplayName(), current.getEmail(), current.getPhotoUrl());
            ensureLastUserRecorded(current.getUid());
        } else {
            // User logged out -> render default logged out UI
            showLoggedOut();
        }
    }

    /**
     * Records current user's UID in SharedPreferences if no previous user was recorded.
     *
     * @param currentUid Firebase User UID string.
     */
    private void ensureLastUserRecorded(@NonNull String currentUid) {
        if (!isAdded()) return;
        SharedPreferences prefs =
                requireContext().getSharedPreferences(PREF_USER_SESSION, Context.MODE_PRIVATE);
        String lastUid = prefs.getString(KEY_LAST_USER_ID, null);
        if (lastUid == null) {
            prefs.edit().putString(KEY_LAST_USER_ID, currentUid).apply();
        }
    }

    /**
     * Handles auth button click to trigger sign out if signed in, or sign in if signed out.
     */
    private void onAuthButtonClicked() {
        if (isSignedIn) {
            signOut();
        } else if (!isSigningIn) {
            signIn();
        }
    }

    /**
     * Step 1: Launches Google Sign-In prompt via Android CredentialManager API.
     */
    private void signIn() {
        setSigningIn(true);

        // Build Google Sign-In option with Web Client ID from string resources
        GetSignInWithGoogleOption option =
                new GetSignInWithGoogleOption.Builder(getString(R.string.default_web_client_id)).build();
        GetCredentialRequest request = new GetCredentialRequest.Builder()
                .addCredentialOption(option)
                .build();

        // Request credential asynchronously
        credentialManager.getCredentialAsync(
                requireContext(), request, new CancellationSignal(),
                ContextCompat.getMainExecutor(requireContext()),
                new CredentialManagerCallback<>() {
                    @Override
                    public void onResult(GetCredentialResponse result) {
                        if (!isUiAlive()) return;
                        handleCredential(result.getCredential());
                    }

                    @Override
                    public void onError(@NonNull GetCredentialException e) {
                        if (!isUiAlive()) return;
                        setSigningIn(false);

                        // Handle user cancellation gracefully
                        if (e instanceof GetCredentialCancellationException) {
                            Log.w(TAG, "Sign-in cancelled", e);
                            return;
                        }
                        showError(R.string.sign_in_failed, e);
                    }
                });
    }

    /**
     * Step 2: Parses Google ID Token from received Credential.
     *
     * @param credential The credential returned from CredentialManager.
     */
    private void handleCredential(Credential credential) {
        boolean isGoogleToken = credential instanceof CustomCredential
                && GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL.equals(credential.getType());
        if (!isGoogleToken) {
            setSigningIn(false);
            return;
        }

        try {
            CustomCredential customCredential = (CustomCredential) credential;
            GoogleIdTokenCredential google = GoogleIdTokenCredential.createFrom(customCredential.getData());
            signInToFirebase(google.getIdToken());
        } catch (Exception e) {
            setSigningIn(false);
            showError(R.string.sign_in_failed, e);
        }
    }

    /**
     * Step 3: Authenticates with Firebase Auth using the Google ID Token.
     *
     * @param idToken The Google OAuth ID Token string.
     */
    private void signInToFirebase(String idToken) {
        AuthCredential firebaseCred = GoogleAuthProvider.getCredential(idToken, null);

        FirebaseAuth.getInstance().signInWithCredential(firebaseCred)
                .addOnCompleteListener(requireActivity(), task -> {
                    if (!isUiAlive()) return;

                    FirebaseUser user = (task.isSuccessful() && task.getResult() != null)
                            ? task.getResult().getUser()
                            : null;

                    setSigningIn(false);

                    if (user == null) {
                        showError(R.string.sign_in_failed, task.getException());
                        return;
                    }

                    // Check if account switched and clear previous user's local files if needed
                    checkAndHandleUserChange(user.getUid());

                    // Display signed-in user details
                    showUser(user.getDisplayName(), user.getEmail(), user.getPhotoUrl());
                    toast(R.string.signed_in_success);
                });
    }

    /**
     * Clears local files if user switched accounts to maintain data privacy.
     *
     * @param newUid Newly authenticated user's UID.
     */
    private void checkAndHandleUserChange(@NonNull String newUid) {
        SharedPreferences prefs =
                requireContext().getSharedPreferences(PREF_USER_SESSION, Context.MODE_PRIVATE);
        String lastUid = prefs.getString(KEY_LAST_USER_ID, null);

        if (lastUid != null && !Objects.equals(lastUid, newUid)) {
            Log.d(TAG, "Different user signed in. Clearing local files from previous user.");
            LocalFileManager localFileManager = new LocalFileManager(requireContext());
            localFileManager.clearAllLocalFiles();

            // Reset sync timestamps
            requireContext().getSharedPreferences("sync_prefs", Context.MODE_PRIVATE)
                    .edit()
                    .clear()
                    .apply();
        }

        prefs.edit().putString(KEY_LAST_USER_ID, newUid).apply();
    }

    /**
     * Signs out from Firebase Auth and clears CredentialManager account state.
     */
    private void signOut() {
        FirebaseAuth.getInstance().signOut();
        showLoggedOut();
        toast(R.string.signed_out_success);

        // Clear Google credential state
        credentialManager.clearCredentialStateAsync(
                new ClearCredentialStateRequest(), new CancellationSignal(),
                ContextCompat.getMainExecutor(requireContext()),
                new CredentialManagerCallback<>() {
                    @Override
                    public void onResult(Void result) { }

                    @Override
                    public void onError(@NonNull ClearCredentialException e) {
                        Log.w(TAG, "Could not clear credential state", e);
                    }
                });
    }

    /**
     * Updates header UI with user name, email, and avatar image via Glide.
     *
     * @param name     User display name.
     * @param email    User email address.
     * @param photoUrl User profile picture Uri.
     */
    private void showUser(@Nullable String name, @Nullable String email, @Nullable Uri photoUrl) {
        isSignedIn = true;
        tvName.setText(Objects.requireNonNullElseGet(name, () -> getString(R.string.default_user_name)));
        tvEmail.setText(Objects.requireNonNullElse(email, ""));
        btnAuth.setText(R.string.sign_out);

        Glide.with(this)
                .load(photoUrl)
                .disallowHardwareConfig()
                .placeholder(R.drawable.ic_person)
                .error(R.drawable.ic_person)
                .fallback(R.drawable.ic_person)
                .into(imgAvatar);
    }

    /**
     * Resets header UI to logged out placeholder state.
     */
    private void showLoggedOut() {
        isSignedIn = false;
        tvName.setText(getString(R.string.not_signed_in));
        tvEmail.setText("");
        btnAuth.setText(R.string.sign_in);
        imgAvatar.setImageResource(R.drawable.ic_person);
    }

    /**
     * Logs error details to Logcat and displays a friendly user Toast message.
     *
     * @param messageRes String resource ID for user message.
     * @param cause      Throwable cause for logcat.
     */
    private void showError(@StringRes int messageRes, @Nullable Throwable cause) {
        Log.e(TAG, getString(messageRes), cause);
        toast(messageRes);
    }

    /**
     * Displays a short Toast message.
     *
     * @param messageRes String resource ID.
     */
    private void toast(@StringRes int messageRes) {
        if (isAdded()) {
            Toast.makeText(requireContext(), messageRes, Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * Inner PreferenceFragmentCompat rendering settings options from preferences.xml
     * (Theme, Auto Cloud Sync, Clear Cache, Note, About).
     */
    public static class SettingsPreferencesFragment extends PreferenceFragmentCompat {

        /**
         * Binds preferences.xml layout and configures change & click listeners for each setting item.
         *
         * @param savedInstanceState Saved state bundle.
         * @param rootKey            Root key string.
         */
        @Override
        public void onCreatePreferences(@Nullable Bundle savedInstanceState, @Nullable String rootKey) {
            setPreferencesFromResource(R.xml.preferences, rootKey);

            // Handler for Note dialog explanation
            Preference note = findPreference("pref_note");
            if (note != null) {
                note.setOnPreferenceClickListener(p -> {
                    new MaterialAlertDialogBuilder(requireContext())
                            .setTitle(R.string.pref_note_title)
                            .setMessage(R.string.pref_note_dialog_message)
                            .setPositiveButton(android.R.string.ok, null)
                            .show();
                    return true;
                });
            }

            // Handler for About version info toast
            Preference about = findPreference("pref_about");
            if (about != null) {
                about.setOnPreferenceClickListener(p -> {
                    Toast.makeText(requireContext(), "Student Locker v1.0", Toast.LENGTH_SHORT).show();
                    return true;
                });
            }

            // Handler for Theme preference selection
            ListPreference themeMode = findPreference("theme_mode");
            if (themeMode != null) {
                themeMode.setOnPreferenceChangeListener((preference, newValue) -> {
                    ThemeManager.applyTheme((String) newValue);
                    return true;
                });

                String savedTheme = themeMode.getValue();
                if (savedTheme == null || savedTheme.isEmpty()) {
                    themeMode.setValue(ThemeManager.THEME_MODE_SYSTEM);
                }
            }

            // Handler for Auto Cloud Sync preference toggle
            SwitchPreferenceCompat autoSync = findPreference("auto_sync");
            if (autoSync != null) {
                autoSync.setOnPreferenceChangeListener((preference, newValue) -> {
                    boolean enabled = Objects.equals(Boolean.TRUE, newValue);
                    Toast.makeText(requireContext(),
                            enabled ? R.string.auto_sync_enabled : R.string.auto_sync_disabled,
                            Toast.LENGTH_SHORT).show();
                    return true;
                });
            }

            // Handler for Clear Cache preference click & size summary
            Preference clearCachePref = findPreference("pref_clear_cache");
            if (clearCachePref != null) {
                updateCacheSizeDisplay(clearCachePref);
                clearCachePref.setOnPreferenceClickListener(p -> {
                    new MaterialAlertDialogBuilder(requireContext())
                            .setTitle(R.string.clear_cache_dialog_title)
                            .setMessage(R.string.clear_cache_dialog_message)
                            .setPositiveButton(R.string.clear_cache_title, (dialog, which) -> clearCache(clearCachePref))
                            .setNegativeButton(android.R.string.cancel, null)
                            .show();
                    return true;
                });
            }
        }

        /**
         * Calculates total size of cache folder and updates preference summary text.
         *
         * @param clearCachePref Preference item reference.
         */
        private void updateCacheSizeDisplay(Preference clearCachePref) {
            if (clearCachePref == null || !isAdded()) return;
            long cacheSize = getFolderSize(requireContext().getCacheDir());
            String formattedSize = Formatter.formatShortFileSize(requireContext(), cacheSize);
            clearCachePref.setSummary(getString(R.string.clear_cache_summary_fmt, formattedSize));
        }

        /**
         * Recursively calculates total byte size of a folder and its contents.
         *
         * @param dir Directory file object.
         * @return Cumulative byte count.
         */
        @SuppressWarnings("ReassignedVariable")
        private long getFolderSize(File dir) {
            if (dir == null || !dir.exists()) return 0;
            File[] files = dir.listFiles();
            if (files == null) return 0;

            long total = 0;
            for (File file : files) {
                total += file.isDirectory() ? getFolderSize(file) : file.length();
            }
            return total;
        }

        /**
         * Deletes temporary cache files and refreshes cache size display.
         *
         * @param clearCachePref Preference item reference.
         */
        private void clearCache(Preference clearCachePref) {
            File cacheDir = requireContext().getCacheDir();
            if (cacheDir != null && cacheDir.exists()) {
                deleteContents(cacheDir);
            }
            Toast.makeText(requireContext(), R.string.clear_cache_success, Toast.LENGTH_SHORT).show();
            updateCacheSizeDisplay(clearCachePref);
        }

        /**
         * Recursively deletes all files and sub-directories within a directory.
         *
         * @param dir Target directory file.
         */
        private void deleteContents(File dir) {
            File[] files = dir.listFiles();
            if (files != null) {
                for (File file : files) {
                    if (file.isDirectory()) {
                        deleteContents(file);
                    }
                    boolean deleted = file.delete();
                    if (!deleted) {
                        Log.w(TAG, "Failed to delete cache file: " + file.getAbsolutePath());
                    }
                }
            }
        }
    }
}
