package dev.caraalink.settings

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat

class SettingsActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            supportFragmentManager
                .beginTransaction()
                .replace(android.R.id.content, RootPreferenceFragment())
                .commit()
        }
    }

    class RootPreferenceFragment : PreferenceFragmentCompat() {

        // AA has no mid-session resolution/DPI renegotiation (confirmed --
        // see claude/roadmap.md): the only way a changed setting here takes
        // effect on an already-running AA session is a full reconnect,
        // which CarSession arms dev.caraalink.aa.AaReconnectBus to do.
        private val videoSettingKeys = setOf(
            "car_orientation", "video_resolution_mode", "video_resolution_custom_width",
            "video_resolution_custom_height", "video_frame_rate", "video_dpi_auto", "video_dpi_manual",
            "aa_auto_crop", "video_downscale_720p",
        )
        private val prefsListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key in videoSettingKeys) {
                updateDpiSummary()
                val reconnect = dev.caraalink.aa.AaReconnectBus.onVideoSettingsChanged
                if (reconnect != null) {
                    Toast.makeText(requireContext(), dev.caraalink.R.string.toast_reconnecting_aa, Toast.LENGTH_SHORT).show()
                    reconnect()
                }
            }
        }

        override fun onResume() {
            super.onResume()
            preferenceManager.sharedPreferences?.registerOnSharedPreferenceChangeListener(prefsListener)
            // Back from Android's own access screen, or access taken away since: say which.
            findPreference<Preference>("car_lyrics_access")?.summary = getString(
                if (dev.caraalink.lyrics.NowPlayingListener.granted(requireContext())) {
                    dev.caraalink.R.string.pref_car_lyrics_access_ok
                } else {
                    dev.caraalink.R.string.pref_car_lyrics_access_missing
                },
            )
        }

        /** Opens Android's Notification access screen, which lets the lyrics see what's playing. */
        private fun askLyricsAccess() {
            val context = requireContext()
            Toast.makeText(context, dev.caraalink.R.string.lyrics_access_needed, Toast.LENGTH_LONG).show()
            // Android 11+ opens straight on this app's switch; older ones show the full list.
            val direct = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
                    android.provider.Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                    dev.caraalink.lyrics.NowPlayingListener.component(context).flattenToString(),
                )
            } else null
            runCatching { startActivity(direct!!) }.recoverCatching {
                startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
        }

        override fun onPause() {
            preferenceManager.sharedPreferences?.unregisterOnSharedPreferenceChangeListener(prefsListener)
            super.onPause()
        }

        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            setPreferencesFromResource(dev.caraalink.R.xml.root_preferences, rootKey)
            updateDpiSummary()

            findPreference<Preference>("developer_tools")?.setOnPreferenceClickListener {
                startActivity(Intent(requireContext(), dev.caraalink.diagnostics.DeveloperToolsActivity::class.java))
                true
            }
            findPreference<Preference>("voice_download_packs")?.setOnPreferenceClickListener {
                val asked = dev.caraalink.voice.VoiceCommands.downloadLanguagePacks(requireContext())
                // Try on-device again next drive, now that the packs may arrive.
                if (asked) dev.caraalink.settings.AppSettings.setVoiceRecognizerStep(requireContext(), 0)
                Toast.makeText(
                    requireContext(),
                    if (asked) dev.caraalink.R.string.voice_packs_asked else dev.caraalink.R.string.voice_packs_unavailable,
                    Toast.LENGTH_LONG,
                ).show()
                true
            }
            findPreference<Preference>("car_lyrics")?.setOnPreferenceChangeListener { _, on ->
                if (on == true && !dev.caraalink.lyrics.NowPlayingListener.granted(requireContext())) askLyricsAccess()
                true
            }
            findPreference<Preference>("car_lyrics_access")?.setOnPreferenceClickListener {
                askLyricsAccess()
                true
            }
            findPreference<Preference>("car_profiles")?.setOnPreferenceClickListener {
                showCarProfilesDialog()
                true
            }
            findPreference<Preference>("check_for_updates_now")?.setOnPreferenceClickListener {
                dev.caraalink.update.UpdateChecker.checkNow(requireContext(), manual = true)
                true
            }
        }

        private fun showCarProfilesDialog() {
            val context = requireContext()
            val profiles = CarProfiles.listProfiles(context)
            val items = (profiles + getString(dev.caraalink.R.string.profiles_save_new)).toTypedArray()
            android.app.AlertDialog.Builder(context)
                .setTitle(dev.caraalink.R.string.pref_car_profiles_title)
                .setItems(items) { _, index ->
                    if (index == profiles.size) {
                        promptSaveProfile()
                    } else {
                        showProfileActionsDialog(profiles[index])
                    }
                }
                .setNegativeButton(dev.caraalink.R.string.action_close, null)
                .show()
        }

        private fun promptSaveProfile() {
            val context = requireContext()
            val input = android.widget.EditText(context).apply { hint = getString(dev.caraalink.R.string.profiles_name_hint) }
            android.app.AlertDialog.Builder(context)
                .setTitle(dev.caraalink.R.string.profiles_save_as)
                .setView(input)
                .setPositiveButton(dev.caraalink.R.string.action_save) { _, _ ->
                    val name = input.text.toString().trim()
                    if (name.isNotEmpty()) {
                        CarProfiles.saveProfile(context, name)
                        Toast.makeText(context, getString(dev.caraalink.R.string.profiles_saved, name), Toast.LENGTH_SHORT).show()
                    }
                }
                .setNegativeButton(dev.caraalink.R.string.action_cancel, null)
                .show()
        }

        private fun showProfileActionsDialog(name: String) {
            val context = requireContext()
            android.app.AlertDialog.Builder(context)
                .setTitle(name)
                .setItems(arrayOf(getString(dev.caraalink.R.string.action_load), getString(dev.caraalink.R.string.action_delete))) { _, which ->
                    if (which == 0) {
                        CarProfiles.loadProfile(context, name)
                        Toast.makeText(context, getString(dev.caraalink.R.string.profiles_loaded, name), Toast.LENGTH_SHORT).show()
                    } else {
                        CarProfiles.deleteProfile(context, name)
                        Toast.makeText(context, getString(dev.caraalink.R.string.profiles_deleted, name), Toast.LENGTH_SHORT).show()
                    }
                }
                .setNegativeButton(dev.caraalink.R.string.action_cancel, null)
                .show()
        }

        /**
         * Shows the actual computed density value so the owner can see what's
         * really being sent while calibrating manually -- empirically (not
         * the simple dp=px*density/160 model originally assumed), a HIGHER
         * declared density makes AA's UI look SMALLER on a real car screen,
         * confirmed from live testing. No confirmed correct target value
         * yet, so this doesn't change the formula, just makes the current
         * number visible instead of hidden.
         */
        private fun updateDpiSummary() {
            val context = requireContext()
            val config = dev.caraalink.aa.AaServiceDiscovery.configFromSettings(context)
            findPreference<androidx.preference.SwitchPreferenceCompat>("video_dpi_auto")?.summary =
                getString(dev.caraalink.R.string.pref_video_dpi_auto_summary_current, config.density)
            findPreference<Preference>("video_dpi_manual")?.summary =
                getString(dev.caraalink.R.string.pref_video_dpi_manual_summary_current, config.density)
        }
    }
}
