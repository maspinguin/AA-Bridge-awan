package dev.caraalink.settings

import dev.caraalink.drive.SpeedometerView
import dev.caraalink.lyrics.LyricStrip
import dev.caraalink.voice.VoiceLanguage
import dev.caraalink.wireless.RememberedCar
import android.content.Context
import androidx.preference.PreferenceManager

/**
 * Typed reads over the preferences declared in res/xml/root_preferences.xml.
 * Nothing in the capture/protocol pipeline consumes these yet — they're wired
 * up as that code lands (see claude/roadmap.md Phase 2/3). Keys here must
 * stay in sync with root_preferences.xml.
 */
object AppSettings {

    enum class ResolutionMode { AUTO, CUSTOM }
    enum class UsbRoleOverride { AUTO, FORCE_ACCESSORY, FORCE_HOST }
    enum class AaAudioRoute { BT_PREFERRED, DEVICE_ONLY, PHONE_DIRECT }
    enum class CarOrientation { AUTO, LANDSCAPE, PORTRAIT }
    enum class AaFillMode { FIT, FILL }

    private fun prefs(context: Context) =
        PreferenceManager.getDefaultSharedPreferences(context)

    fun setupComplete(context: Context): Boolean = prefs(context).getBoolean("setup_complete", false)
    fun setSetupComplete(context: Context, value: Boolean) = prefs(context).edit().putBoolean("setup_complete", value).apply()
    fun devModeConfirmed(context: Context): Boolean = prefs(context).getBoolean("dev_mode_confirmed", false)
    fun setDevModeConfirmed(context: Context, value: Boolean) = prefs(context).edit().putBoolean("dev_mode_confirmed", value).apply()
    fun carConnectedOnce(context: Context): Boolean = prefs(context).getBoolean("car_connected_once", false)
    fun setCarConnectedOnce(context: Context) = prefs(context).edit().putBoolean("car_connected_once", true).apply()



    fun wirelessCar(context: Context): RememberedCar? {
        val p = prefs(context)
        val address = p.getString("wireless_car_address", null) ?: return null
        return RememberedCar(p.getString("wireless_car_name", null) ?: address, address)
    }

    fun setWirelessCar(context: Context, car: RememberedCar?) = prefs(context).edit()
        .putString("wireless_car_name", car?.name).putString("wireless_car_address", car?.address).apply()

    fun resolutionMode(context: Context): ResolutionMode =
        when (prefs(context).getString("video_resolution_mode", "auto")) {
            "custom" -> ResolutionMode.CUSTOM
            else -> ResolutionMode.AUTO
        }

    /** Only meaningful when [resolutionMode] is CUSTOM; null falls back to AUTO behavior. */
    fun customResolution(context: Context): Pair<Int, Int>? {
        val w = prefs(context).getString("video_resolution_custom_width", null)?.toIntOrNull()
        val h = prefs(context).getString("video_resolution_custom_height", null)?.toIntOrNull()
        return if (w != null && h != null) w to h else null
    }

    /**
     * Shape of the actual head unit panel -- picks which AA resolution set
     * is valid. Defaults to AUTO, which goes by what the car itself reported
     * in its `CONFIG_CAPTURE` ([dev.caraalink.link.CarScreenInfo]); the
     * manual landscape/portrait options stay for when that hasn't happened
     * yet (e.g. the on-phone preview before ever connecting to a car) or the
     * car is wrong/unavailable.
     */
    fun carOrientation(context: Context): CarOrientation =
        when (prefs(context).getString("car_orientation", "auto")) {
            "landscape" -> CarOrientation.LANDSCAPE
            "portrait" -> CarOrientation.PORTRAIT
            else -> CarOrientation.AUTO
        }

    fun frameRate(context: Context): Int =
        prefs(context).getString("video_frame_rate", "30")?.toIntOrNull() ?: 30

    fun videoBitrateKbps(context: Context): Int =
        prefs(context).getString("video_bitrate_kbps", "6000")?.toIntOrNull() ?: 6000

    /**
     * Auto-detect replicates the exact formula CarDisplay.attach() already
     * uses for the car's own virtual display -- scaled off the video's own
     * [width]x[height], not the phone's screen density (that sized the car
     * home screen correctly; the phone's own density has nothing to do with
     * how big things render on the car's panel). Manual is a straight AA
     * `density` value.
     */
    fun videoDpi(context: Context, width: Int, height: Int): Int {
        if (videoDpiAuto(context)) {
            return (minOf(width, height) / 720f * 213).toInt().coerceIn(120, 320)
        }
        return manualVideoDpi(context)
    }

    /** True if the auto-DPI formula is in use; false means a manual value was set. */
    fun videoDpiAuto(context: Context): Boolean = prefs(context).getBoolean("video_dpi_auto", true)

    fun manualVideoDpi(context: Context): Int =
        prefs(context).getString("video_dpi_manual", "160")?.toIntOrNull() ?: 160

    fun audioSampleRateHz(context: Context): Int =
        prefs(context).getString("audio_sample_rate", "48000")?.toIntOrNull() ?: 48000

    fun audioStereo(context: Context): Boolean =
        prefs(context).getBoolean("audio_stereo", true)

    fun autoReconnectUsb(context: Context): Boolean =
        prefs(context).getBoolean("auto_reconnect_usb", true)

    /** Debug-only. USB role is CONFIRMED (phone = accessory) — see claude/roadmap.md. */
    fun usbRoleOverride(context: Context): UsbRoleOverride =
        when (prefs(context).getString("usb_role_override", "auto")) {
            "accessory" -> UsbRoleOverride.FORCE_ACCESSORY
            "host" -> UsbRoleOverride.FORCE_HOST
            else -> UsbRoleOverride.AUTO
        }

    fun verboseLogging(context: Context): Boolean =
        prefs(context).getBoolean("debug_verbose_logging", false)

    fun debugOverlay(context: Context): Boolean =
        prefs(context).getBoolean("debug_overlay", false)

    fun autoSaveCrashLog(context: Context): Boolean =
        prefs(context).getBoolean("auto_save_crash_log", true)

    /**
     * When on (default), `AaServiceDiscovery.configFromSettings()` computes
     * `width_margin`/`height_margin` automatically from the car's real
     * reported screen size (CarScreenInfo) vs. the chosen AA resolution's
     * aspect ratio, instead of leaving it at 0 (plain letterbox/pillarbox)
     * or requiring a manually-typed debug value. The per-side-vs-total
     * semantics of the wire field are still unconfirmed (claude/roadmap.md)
     * -- turn this off if a live test shows the crop going the wrong way.
     */
    fun aaAutoCrop(context: Context): Boolean =
        prefs(context).getBoolean("aa_auto_crop", true)

    /**
     * Separate from Custom resolution (which is an exact owner-typed WxH):
     * a one-tap "send AA a smaller frame" toggle. AA's own adaptive bitrate
     * is out of our control (confirmed: no bitrate field in its
     * VideoConfiguration proto at all -- see AaServiceDiscovery docs), so
     * the one lever left for blockiness is fewer pixels per frame at the
     * same bitrate. Only applies to the plain auto-resolution path --
     * Custom resolution still wins outright when it's set.
     */
    fun videoDownscale720p(context: Context): Boolean =
        prefs(context).getBoolean("video_downscale_720p", true)

    /** Moves every install once onto 720p at 30 fps, which tested much faster than 1080p at 60. */
    fun applyFastVideoDefaults(context: Context) {
        val p = prefs(context)
        if (p.getBoolean("fast_video_defaults", false)) return
        p.edit().putBoolean("video_downscale_720p", true).putString("video_frame_rate", "30")
            .putBoolean("fast_video_defaults", true).apply()
    }

    /**
     * AA only offers 9 fixed resolutions (see AaServiceDiscovery), none of
     * which matches CarbitLink's own 2.67:1 panel (confirmed: 1920x720) --
     * so AA's video can never exactly fill that screen no matter which of
     * the 9 is picked. FIT (default) letterboxes/pillarboxes so nothing is
     * ever cropped; FILL scales up to cover the whole panel at the cost of
     * clipping some of AA's UI off the top/bottom or sides.
     */
    fun aaFillMode(context: Context): AaFillMode =
        when (prefs(context).getString("aa_fill_mode", "fit")) {
            "fill" -> AaFillMode.FILL
            else -> AaFillMode.FIT
        }

    fun aaAudioRoute(context: Context): AaAudioRoute =
        when (prefs(context).getString("aa_audio_route", "phone_direct")) {
            "device_only" -> AaAudioRoute.DEVICE_ONLY
            "bt_preferred" -> AaAudioRoute.BT_PREFERRED
            else -> AaAudioRoute.PHONE_DIRECT
        }

    /** "Halo awan, lagu berikutnya": wake word plus next/previous/pause/play, see VoiceCommands. */
    fun voiceCommands(context: Context): Boolean =
        prefs(context).getBoolean("voice_commands", true)

    fun voiceWakeWord(context: Context): String =
        prefs(context).getString("voice_wake_word", null)?.trim()?.takeIf { it.isNotEmpty() } ?: "halo awan"

    /** Null is Auto: Indonesian or English, replying in whichever the command was said in. */
    fun voiceLanguage(context: Context): VoiceLanguage? =
        when (prefs(context).getString("voice_language", "auto")) {
            "id" -> VoiceLanguage.ID
            "en" -> VoiceLanguage.EN
            else -> null
        }

    /** The wake word alone opens Google Assistant in Android Auto instead of answering "Ya?". */
    fun voiceWakeAssistant(context: Context): Boolean =
        prefs(context).getBoolean("voice_wake_assistant", true)

    fun voiceReply(context: Context): Boolean =
        prefs(context).getBoolean("voice_reply", true)

    /** Set once the first launch asked the phone for the speech packs, so it asks only once per install. */
    fun voicePacksRequested(context: Context): Boolean = prefs(context).getBoolean("voice_packs_requested", false)
    fun setVoicePacksRequested(context: Context) = prefs(context).edit().putBoolean("voice_packs_requested", true).apply()

    /**
     * How far the speech recognizer had to step down on this phone, so the next drive starts there
     * instead of failing through the steps again: 0 on-device, 1 regular, 2 online, 3 the phone's own language.
     */
    fun voiceRecognizerStep(context: Context): Int = prefs(context).getInt("voice_recognizer_step", 0)
    fun setVoiceRecognizerStep(context: Context, step: Int) = prefs(context).edit().putInt("voice_recognizer_step", step).apply()

    fun voiceLogHeard(context: Context): Boolean =
        prefs(context).getBoolean("voice_log_heard", false)

    /** The playing song's lyrics on a strip over Android Auto, see CarLyrics. Off by default: it covers part of the screen. */
    fun carLyrics(context: Context): Boolean =
        prefs(context).getBoolean("car_lyrics", false)

    /** Off: each drive starts with lyrics hidden until "<wake word>, tampilkan lirik". */
    fun carLyricsStartShown(context: Context): Boolean =
        prefs(context).getBoolean("car_lyrics_start_shown", true)
    fun setCarLyricsStartShown(context: Context, value: Boolean) =
        prefs(context).edit().putBoolean("car_lyrics_start_shown", value).apply()

    fun carLyricsPosition(context: Context): LyricStrip.Position =
        when (prefs(context).getString("car_lyrics_position", "bottom")) {
            "top" -> LyricStrip.Position.TOP
            else -> LyricStrip.Position.BOTTOM
        }

    fun carLyricsSize(context: Context): LyricStrip.Size =
        when (prefs(context).getString("car_lyrics_size", "medium")) {
            "small" -> LyricStrip.Size.SMALL
            "large" -> LyricStrip.Size.LARGE
            else -> LyricStrip.Size.MEDIUM
        }

    fun carLyricsStyle(context: Context): LyricStrip.Style =
        when (prefs(context).getString("car_lyrics_style", "pill")) {
            "band" -> LyricStrip.Style.BAND
            "text" -> LyricStrip.Style.TEXT
            else -> LyricStrip.Style.PILL
        }

    /** The line after the current one, smaller and dimmer, under it. */
    fun carLyricsNextLine(context: Context): Boolean =
        prefs(context).getBoolean("car_lyrics_next_line", false)

    fun carLyricsNightDim(context: Context): Boolean =
        prefs(context).getBoolean("car_lyrics_night_dim", true)

    /** Parked-only big lyrics, by voice ("<wake word>, mode karaoke"). */
    fun karaoke(context: Context): Boolean =
        prefs(context).getBoolean("car_lyrics_karaoke", true)

    /** "<wake word>, lagu apa ini?" answers with the title and artist. */
    fun voiceNowPlaying(context: Context): Boolean =
        prefs(context).getBoolean("voice_now_playing", true)

    // Drive features, see dev.caraalink.drive.

    fun speedometer(context: Context): Boolean =
        prefs(context).getBoolean("speedometer", false)

    fun speedometerCorner(context: Context): SpeedometerView.Corner =
        when (prefs(context).getString("speedometer_corner", "bottom_left")) {
            "top_left" -> SpeedometerView.Corner.TOP_LEFT
            "top_right" -> SpeedometerView.Corner.TOP_RIGHT
            "bottom_right" -> SpeedometerView.Corner.BOTTOM_RIGHT
            else -> SpeedometerView.Corner.BOTTOM_LEFT
        }

    /** The speedometer turns red from this speed; 0 never. */
    fun speedometerWarnKmh(context: Context): Int =
        prefs(context).getString("speedometer_warn_kmh", "0")?.toIntOrNull() ?: 0

    /** How many volume steps the music may go up at speed; 0 off. */
    fun speedVolumeSteps(context: Context): Int =
        prefs(context).getString("speed_volume", "0")?.toIntOrNull()?.coerceIn(0, 3) ?: 0

    /** Minutes of driving before suggesting a break; 0 off. */
    fun restReminderMinutes(context: Context): Int =
        prefs(context).getString("rest_reminder_minutes", "120")?.toIntOrNull() ?: 120

    fun parkingSpot(context: Context): Boolean =
        prefs(context).getBoolean("parking_spot", true)

    /** Presses play once the car connects, if nothing is playing. */
    fun autoResumeMusic(context: Context): Boolean =
        prefs(context).getBoolean("auto_resume_music", false)

    /** The small Saweria link at the foot of Home. */
    fun homeDonateLink(context: Context): Boolean =
        prefs(context).getBoolean("home_donate_link", true)

    fun updateAutoCheck(context: Context): Boolean =
        prefs(context).getBoolean("update_auto_check", true)
}
