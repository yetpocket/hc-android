package dev.herdr.core.terminal

/**
 * JNI bridge to native `libghostty.so` (compiled from open-source Ghostty `libghostty-vt`
 * for Android arm64-v8a). Automatically falls back when running on non-Android JVM tests.
 */
object GhosttyNativeBridge {

    val isAvailable: Boolean = runCatching {
        System.loadLibrary("ghostty")
        true
    }.getOrDefault(false)

    @JvmStatic external fun nativeCreate(cols: Int, rows: Int): Long
    @JvmStatic external fun nativeDestroy(handle: Long)
    @JvmStatic external fun nativeWrite(handle: Long, data: ByteArray, offset: Int, length: Int)
    @JvmStatic external fun nativeResize(handle: Long, cols: Int, rows: Int, cellWidthPx: Int, cellHeightPx: Int)
    @JvmStatic external fun nativeReset(handle: Long)
    @JvmStatic external fun nativeScrollDelta(handle: Long, delta: Int)
    @JvmStatic external fun nativeScrollBottom(handle: Long)
    @JvmStatic external fun nativeSnapshot(
        handle: Long,
        outCodepoints: IntArray,
        outFg: IntArray,
        outBg: IntArray,
        outStyle: IntArray,
        outMeta: IntArray,
    ): Boolean
    @JvmStatic external fun nativeGetTitle(handle: Long): String
    @JvmStatic external fun nativeGetPwd(handle: Long): String
    @JvmStatic external fun nativePollProgramStatus(handle: Long): String?
}
