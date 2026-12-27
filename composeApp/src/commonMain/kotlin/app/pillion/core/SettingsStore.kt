package app.pillion.core

/**
 * Persists user preferences across launches. The UI depends on this abstraction (DIP); platforms
 * provide it (Android: SharedPreferences). A null store simply means "use defaults" (e.g. previews).
 */
interface SettingsStore {
    fun imageQuality(): Int = 40
    fun setImageQuality(value: Int) {}
    fun frameLimit(): Int = 15
    fun setFrameLimit(value: Int) {}

    /** The safety notice has been read and accepted on this phone. */
    fun noticeAccepted(): Boolean = false
    fun setNoticeAccepted() {}

    /** Last choice on the home screen: the app's own map instead of a shared app. */
    fun mapFirst(): Boolean = false
    fun setMapFirst(value: Boolean) {}

    fun themeMode(): ThemeMode
    fun setThemeMode(mode: ThemeMode)

    /** Whether the user has opted into "dedicated dash display" mode (completed onboarding). */
    fun dashEnabled(): Boolean
    fun setDashEnabled(enabled: Boolean)

    /** Virtual display resolution for the dedicated dash helper. */
    fun dashResolution(): DashResolution
    fun setDashResolution(resolution: DashResolution)

    /** Crop/zoom used for both normal mirroring and the dedicated dash helper. */
    fun mirrorZoomPercent(): Int
    fun setMirrorZoomPercent(percent: Int)

    /** Area kept visible when zoom crops the captured image. */
    fun mirrorFocus(): MirrorFocus
    fun setMirrorFocus(focus: MirrorFocus)

    /** Show a compact turn panel while Google Maps has active navigation. */
    fun googleMapsOverlayEnabled(): Boolean
    fun setGoogleMapsOverlayEnabled(enabled: Boolean)

    /** Keep Google Maps turn directions streaming over Bluetooth while the phone display is off. */
    fun screenOffDirectionsEnabled(): Boolean
    fun setScreenOffDirectionsEnabled(enabled: Boolean)

    /** The head-unit the user picked at onboarding ([app.pillion.core.headunit.HeadUnitProfile.id]),
     *  or null if they haven't chosen yet (→ show the bike-selection screen). */
    fun selectedBikeId(): String?
    fun setSelectedBikeId(id: String)
}
