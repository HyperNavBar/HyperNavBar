package cn.ianzb.hypernavbar.hook.prefs

/** Shared slider bounds for the settings UI and the SystemUI renderer. */
enum class GesturePillSlider(
    val key: String,
    val default: Float,
    val min: Float,
    val max: Float,
    val legacyKey: String? = null,
) {
    HEIGHT(HookKeys.GESTURE_PILL_HEIGHT, 100f, 40f, 225f),
    WIDTH(HookKeys.GESTURE_PILL_WIDTH, 100f, 40f, 175f),
    OPACITY(HookKeys.GESTURE_PILL_OPACITY, 30f, 0f, 100f),
    BOTTOM(HookKeys.GESTURE_PILL_BOTTOM, 0f, -12f, 16f),
    BLUR_RADIUS(HookKeys.GESTURE_PILL_BLUR_RADIUS, 12f, 1f, 64f),
    STROKE_WIDTH(HookKeys.GESTURE_PILL_STROKE_WIDTH, 0.5f, 0.5f, 6f),
    STROKE_OPACITY(HookKeys.GESTURE_PILL_STROKE_OPACITY, 10f, 0f, 100f),
    FOLLOW_SCALE_X(HookKeys.GESTURE_MOTION_SCALE_X, 100f, 0f, 100f, HookKeys.GESTURE_MOTION_SCALE),
    FOLLOW_SCALE_Y(HookKeys.GESTURE_MOTION_SCALE_Y, 100f, 0f, 100f, HookKeys.GESTURE_MOTION_SCALE),
    FOLLOW_RANGE_X(HookKeys.GESTURE_MOTION_RANGE_X, 10f, 0f, 48f, HookKeys.GESTURE_MOTION_RANGE),
    FOLLOW_RANGE_Y(HookKeys.GESTURE_MOTION_RANGE_Y, 4f, 0f, 48f, HookKeys.GESTURE_MOTION_RANGE),
    RETURN_HOLD(HookKeys.GESTURE_MOTION_HOLD, 0f, 0f, 800f),
    RETURN_SPEED(HookKeys.GESTURE_MOTION_RETURN, 100f, 50f, 200f);

    fun read(): Float {
        val fallback = legacyKey?.let { HookPrefs.getFloat(it, default) }?.takeIf { it.isFinite() } ?: default
        return HookPrefs.getFloat(key, fallback).takeIf { it.isFinite() }?.coerceIn(min, max) ?: default
    }
}
