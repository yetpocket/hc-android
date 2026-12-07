#include <jni.h>
#include <stdint.h>
#include <stdbool.h>
#include <stdlib.h>
#include <string.h>
#include <pthread.h>
#include <ghostty/vt.h>

// Style bitflags matching dev.herdr.core.terminal.VtEmulator
#define HC_STYLE_BOLD       (1 << 0)
#define HC_STYLE_DIM        (1 << 1)
#define HC_STYLE_ITALIC     (1 << 2)
#define HC_STYLE_UNDERLINE  (1 << 3)
#define HC_STYLE_BLINK      (1 << 4)
#define HC_STYLE_INVERSE    (1 << 5)
#define HC_STYLE_HIDDEN     (1 << 6)
#define HC_STYLE_STRIKE     (1 << 7)
#define HC_STYLE_WIDE_LEAD  (1 << 8)
#define HC_STYLE_WIDE_TAIL  (1 << 9)

#define HC_COLOR_DEFAULT    0
#define HC_TAG_RGB          2

typedef struct {
    GhosttyTerminal terminal;
    GhosttyRenderState render_state;
    GhosttyRenderStateRowIterator row_iter;
    GhosttyRenderStateRowCells row_cells;
    pthread_mutex_t lock;
    char last_program_status[512];
    bool program_status_dirty;
} HcGhosttyInstance;

static void on_program_status(
    GhosttyTerminal terminal,
    void* userdata,
    const uint8_t* ptr,
    size_t len
) {
    (void)terminal;
    HcGhosttyInstance* inst = (HcGhosttyInstance*)userdata;
    if (!inst || !ptr || len == 0) return;
    size_t copy_len = len < (sizeof(inst->last_program_status) - 1)
        ? len
        : (sizeof(inst->last_program_status) - 1);
    memcpy(inst->last_program_status, ptr, copy_len);
    inst->last_program_status[copy_len] = '\0';
    inst->program_status_dirty = true;
}

static inline int32_t encode_rgb(GhosttyColorRgb rgb) {
    return (HC_TAG_RGB << 24)
        | (((int32_t)rgb.r & 0xFF) << 16)
        | (((int32_t)rgb.g & 0xFF) << 8)
        | ((int32_t)rgb.b & 0xFF);
}

JNIEXPORT jlong JNICALL
Java_dev_herdr_core_terminal_GhosttyNativeBridge_nativeCreate(
    JNIEnv* env, jclass clazz, jint cols, jint rows
) {
    (void)env;
    (void)clazz;
    HcGhosttyInstance* inst = (HcGhosttyInstance*)calloc(1, sizeof(HcGhosttyInstance));
    if (!inst) return 0;
    pthread_mutex_init(&inst->lock, NULL);

    uint16_t c = (uint16_t)(cols < 10 ? 10 : (cols > 500 ? 500 : cols));
    uint16_t r = (uint16_t)(rows < 4 ? 4 : (rows > 250 ? 250 : rows));

    if (ghostty_terminal_new(NULL, &inst->terminal, c, r) != GHOSTTY_SUCCESS) {
        pthread_mutex_destroy(&inst->lock);
        free(inst);
        return 0;
    }
    if (ghostty_render_state_new(NULL, &inst->render_state) != GHOSTTY_SUCCESS ||
        ghostty_render_state_row_iterator_new(NULL, &inst->row_iter) != GHOSTTY_SUCCESS ||
        ghostty_render_state_row_cells_new(NULL, &inst->row_cells) != GHOSTTY_SUCCESS) {
        if (inst->row_cells) ghostty_render_state_row_cells_free(inst->row_cells);
        if (inst->row_iter) ghostty_render_state_row_iterator_free(inst->row_iter);
        if (inst->render_state) ghostty_render_state_free(inst->render_state);
        ghostty_terminal_free(inst->terminal);
        pthread_mutex_destroy(&inst->lock);
        free(inst);
        return 0;
    }

    // Enable Kitty Graphics Protocol image storage (32 MiB) and Herdr OSC 7501 status callback
    uint64_t kitty_limit = 32ULL * 1024ULL * 1024ULL;
    ghostty_terminal_set(inst->terminal, GHOSTTY_TERMINAL_OPT_KITTY_IMAGE_STORAGE_LIMIT, &kitty_limit);
    ghostty_terminal_set(inst->terminal, GHOSTTY_TERMINAL_OPT_USERDATA, inst);
    ghostty_terminal_set(inst->terminal, GHOSTTY_TERMINAL_OPT_PROGRAM_STATUS, (const void*)on_program_status);

    return (jlong)(uintptr_t)inst;
}

JNIEXPORT void JNICALL
Java_dev_herdr_core_terminal_GhosttyNativeBridge_nativeDestroy(
    JNIEnv* env, jclass clazz, jlong handle
) {
    (void)env;
    (void)clazz;
    HcGhosttyInstance* inst = (HcGhosttyInstance*)(uintptr_t)handle;
    if (!inst) return;
    pthread_mutex_lock(&inst->lock);
    if (inst->row_cells) ghostty_render_state_row_cells_free(inst->row_cells);
    if (inst->row_iter) ghostty_render_state_row_iterator_free(inst->row_iter);
    if (inst->render_state) ghostty_render_state_free(inst->render_state);
    if (inst->terminal) ghostty_terminal_free(inst->terminal);
    pthread_mutex_unlock(&inst->lock);
    pthread_mutex_destroy(&inst->lock);
    free(inst);
}

JNIEXPORT void JNICALL
Java_dev_herdr_core_terminal_GhosttyNativeBridge_nativeWrite(
    JNIEnv* env, jclass clazz, jlong handle, jbyteArray data, jint offset, jint length
) {
    (void)clazz;
    HcGhosttyInstance* inst = (HcGhosttyInstance*)(uintptr_t)handle;
    if (!inst || !data || length <= 0) return;
    jbyte* raw = (*env)->GetByteArrayElements(env, data, NULL);
    if (!raw) return;
    pthread_mutex_lock(&inst->lock);
    ghostty_terminal_vt_write(inst->terminal, (const uint8_t*)(raw + offset), (size_t)length);
    pthread_mutex_unlock(&inst->lock);
    (*env)->ReleaseByteArrayElements(env, data, raw, JNI_ABORT);
}

JNIEXPORT void JNICALL
Java_dev_herdr_core_terminal_GhosttyNativeBridge_nativeResize(
    JNIEnv* env, jclass clazz, jlong handle, jint cols, jint rows, jint cellW, jint cellH
) {
    (void)env;
    (void)clazz;
    HcGhosttyInstance* inst = (HcGhosttyInstance*)(uintptr_t)handle;
    if (!inst) return;
    uint16_t c = (uint16_t)(cols < 10 ? 10 : (cols > 500 ? 500 : cols));
    uint16_t r = (uint16_t)(rows < 4 ? 4 : (rows > 250 ? 250 : rows));
    uint32_t cw = (uint32_t)(cellW > 0 ? cellW : 16);
    uint32_t ch = (uint32_t)(cellH > 0 ? cellH : 32);
    pthread_mutex_lock(&inst->lock);
    ghostty_terminal_resize(inst->terminal, c, r, cw, ch);
    pthread_mutex_unlock(&inst->lock);
}

JNIEXPORT void JNICALL
Java_dev_herdr_core_terminal_GhosttyNativeBridge_nativeReset(
    JNIEnv* env, jclass clazz, jlong handle
) {
    (void)env;
    (void)clazz;
    HcGhosttyInstance* inst = (HcGhosttyInstance*)(uintptr_t)handle;
    if (!inst) return;
    pthread_mutex_lock(&inst->lock);
    ghostty_terminal_reset(inst->terminal);
    pthread_mutex_unlock(&inst->lock);
}

JNIEXPORT void JNICALL
Java_dev_herdr_core_terminal_GhosttyNativeBridge_nativeScrollDelta(
    JNIEnv* env, jclass clazz, jlong handle, jint delta
) {
    (void)env;
    (void)clazz;
    HcGhosttyInstance* inst = (HcGhosttyInstance*)(uintptr_t)handle;
    if (!inst) return;
    GhosttyTerminalScrollViewport sv;
    memset(&sv, 0, sizeof(sv));
    sv.tag = GHOSTTY_SCROLL_VIEWPORT_DELTA;
    sv.value.delta = (intptr_t)delta;
    pthread_mutex_lock(&inst->lock);
    ghostty_terminal_scroll_viewport(inst->terminal, sv);
    pthread_mutex_unlock(&inst->lock);
}

JNIEXPORT void JNICALL
Java_dev_herdr_core_terminal_GhosttyNativeBridge_nativeScrollBottom(
    JNIEnv* env, jclass clazz, jlong handle
) {
    (void)env;
    (void)clazz;
    HcGhosttyInstance* inst = (HcGhosttyInstance*)(uintptr_t)handle;
    if (!inst) return;
    GhosttyTerminalScrollViewport sv;
    memset(&sv, 0, sizeof(sv));
    sv.tag = GHOSTTY_SCROLL_VIEWPORT_BOTTOM;
    pthread_mutex_lock(&inst->lock);
    ghostty_terminal_scroll_viewport(inst->terminal, sv);
    pthread_mutex_unlock(&inst->lock);
}

/**
 * Updates GhosttyRenderState and writes packed viewport cell arrays into caller buffers.
 * outMeta (length >= 8):
 *   [0] cols, [1] rows, [2] cursorCol, [3] cursorRow,
 *   [4] cursorVisible (0/1), [5] isAltScreen (0/1),
 *   [6] mouseTracking (0/1), [7] scrollbackRows
 */
JNIEXPORT jboolean JNICALL
Java_dev_herdr_core_terminal_GhosttyNativeBridge_nativeSnapshot(
    JNIEnv* env,
    jclass clazz,
    jlong handle,
    jintArray outCodepoints,
    jintArray outFg,
    jintArray outBg,
    jintArray outStyle,
    jintArray outMeta
) {
    (void)clazz;
    HcGhosttyInstance* inst = (HcGhosttyInstance*)(uintptr_t)handle;
    if (!inst) return JNI_FALSE;

    pthread_mutex_lock(&inst->lock);
    if (ghostty_render_state_update(inst->render_state, inst->terminal) != GHOSTTY_SUCCESS) {
        pthread_mutex_unlock(&inst->lock);
        return JNI_FALSE;
    }

    uint16_t cols = 0, rows = 0;
    ghostty_render_state_get(inst->render_state, GHOSTTY_RENDER_STATE_DATA_COLS, &cols);
    ghostty_render_state_get(inst->render_state, GHOSTTY_RENDER_STATE_DATA_ROWS, &rows);

    bool cur_vis = false, cur_has = false;
    uint16_t cur_x = 0, cur_y = 0;
    ghostty_render_state_get(inst->render_state, GHOSTTY_RENDER_STATE_DATA_CURSOR_VISIBLE, &cur_vis);
    ghostty_render_state_get(inst->render_state, GHOSTTY_RENDER_STATE_DATA_CURSOR_VIEWPORT_HAS_VALUE, &cur_has);
    if (cur_has) {
        ghostty_render_state_get(inst->render_state, GHOSTTY_RENDER_STATE_DATA_CURSOR_VIEWPORT_X, &cur_x);
        ghostty_render_state_get(inst->render_state, GHOSTTY_RENDER_STATE_DATA_CURSOR_VIEWPORT_Y, &cur_y);
    }

    GhosttyTerminalScreen active_screen = GHOSTTY_TERMINAL_SCREEN_PRIMARY;
    ghostty_terminal_get(inst->terminal, GHOSTTY_TERMINAL_DATA_ACTIVE_SCREEN, &active_screen);

    bool mouse_tracking = false;
    ghostty_terminal_get(inst->terminal, GHOSTTY_TERMINAL_DATA_MOUSE_TRACKING, &mouse_tracking);

    GhosttyTerminalScrollbar sb;
    memset(&sb, 0, sizeof(sb));
    ghostty_terminal_get(inst->terminal, GHOSTTY_TERMINAL_DATA_SCROLLBAR, &sb);
    int32_t scrollback_rows = sb.total > sb.len ? (int32_t)(sb.total - sb.len) : 0;

    jint meta[8];
    meta[0] = (jint)cols;
    meta[1] = (jint)rows;
    meta[2] = cur_has ? (jint)cur_x : -1;
    meta[3] = cur_has ? (jint)cur_y : -1;
    meta[4] = (cur_vis && cur_has) ? 1 : 0;
    meta[5] = (active_screen == GHOSTTY_TERMINAL_SCREEN_ALTERNATE) ? 1 : 0;
    meta[6] = mouse_tracking ? 1 : 0;
    meta[7] = scrollback_rows;
    (*env)->SetIntArrayRegion(env, outMeta, 0, 8, meta);

    jsize cap = (*env)->GetArrayLength(env, outCodepoints);
    size_t needed = (size_t)cols * (size_t)rows;
    if (needed == 0 || (size_t)cap < needed) {
        pthread_mutex_unlock(&inst->lock);
        return JNI_FALSE;
    }

    jint* cps = (*env)->GetIntArrayElements(env, outCodepoints, NULL);
    jint* fgs = (*env)->GetIntArrayElements(env, outFg, NULL);
    jint* bgs = (*env)->GetIntArrayElements(env, outBg, NULL);
    jint* sts = (*env)->GetIntArrayElements(env, outStyle, NULL);

    if (cps && fgs && bgs && sts) {
        ghostty_render_state_get(inst->render_state, GHOSTTY_RENDER_STATE_DATA_ROW_ITERATOR, &inst->row_iter);
        size_t row_idx = 0;
        while (ghostty_render_state_row_iterator_next(inst->row_iter) && row_idx < rows) {
            ghostty_render_state_row_get(inst->row_iter, GHOSTTY_RENDER_STATE_ROW_DATA_CELLS, &inst->row_cells);
            size_t col_idx = 0;
            while (ghostty_render_state_row_cells_next(inst->row_cells) && col_idx < cols) {
                size_t idx = row_idx * cols + col_idx;
                GhosttyCell raw_cell = 0;
                uint32_t cp = ' ';
                GhosttyCellWide wide = GHOSTTY_CELL_WIDE_NARROW;
                if (ghostty_render_state_row_cells_get(inst->row_cells, GHOSTTY_RENDER_STATE_ROW_CELLS_DATA_RAW, &raw_cell) == GHOSTTY_SUCCESS) {
                    uint32_t got_cp = 0;
                    if (ghostty_cell_get(raw_cell, GHOSTTY_CELL_DATA_CODEPOINT, &got_cp) == GHOSTTY_SUCCESS && got_cp != 0) {
                        cp = got_cp;
                    }
                    ghostty_cell_get(raw_cell, GHOSTTY_CELL_DATA_WIDE, &wide);
                }

                GhosttyColorRgb fg_rgb, bg_rgb;
                int32_t fg_enc = HC_COLOR_DEFAULT;
                int32_t bg_enc = HC_COLOR_DEFAULT;
                if (ghostty_render_state_row_cells_get(inst->row_cells, GHOSTTY_RENDER_STATE_ROW_CELLS_DATA_FG_COLOR, &fg_rgb) == GHOSTTY_SUCCESS) {
                    fg_enc = encode_rgb(fg_rgb);
                }
                if (ghostty_render_state_row_cells_get(inst->row_cells, GHOSTTY_RENDER_STATE_ROW_CELLS_DATA_BG_COLOR, &bg_rgb) == GHOSTTY_SUCCESS) {
                    bg_enc = encode_rgb(bg_rgb);
                }

                int32_t flags = 0;
                bool has_styling = false;
                if (ghostty_render_state_row_cells_get(inst->row_cells, GHOSTTY_RENDER_STATE_ROW_CELLS_DATA_HAS_STYLING, &has_styling) == GHOSTTY_SUCCESS && has_styling) {
                    GhosttyStyle style;
                    memset(&style, 0, sizeof(style));
                    style.size = sizeof(GhosttyStyle);
                    if (ghostty_render_state_row_cells_get(inst->row_cells, GHOSTTY_RENDER_STATE_ROW_CELLS_DATA_STYLE, &style) == GHOSTTY_SUCCESS) {
                        if (style.bold) flags |= HC_STYLE_BOLD;
                        if (style.faint) flags |= HC_STYLE_DIM;
                        if (style.italic) flags |= HC_STYLE_ITALIC;
                        if (style.underline != 0) flags |= HC_STYLE_UNDERLINE;
                        if (style.blink) flags |= HC_STYLE_BLINK;
                        if (style.inverse) flags |= HC_STYLE_INVERSE;
                        if (style.invisible) flags |= HC_STYLE_HIDDEN;
                        if (style.strikethrough) flags |= HC_STYLE_STRIKE;
                    }
                }
                if (wide == GHOSTTY_CELL_WIDE_WIDE) flags |= HC_STYLE_WIDE_LEAD;
                else if (wide == GHOSTTY_CELL_WIDE_SPACER_TAIL) flags |= HC_STYLE_WIDE_TAIL;

                cps[idx] = (jint)cp;
                fgs[idx] = fg_enc;
                bgs[idx] = bg_enc;
                sts[idx] = flags;
                col_idx++;
            }
            for (; col_idx < cols; col_idx++) {
                size_t idx = row_idx * cols + col_idx;
                cps[idx] = ' ';
                fgs[idx] = HC_COLOR_DEFAULT;
                bgs[idx] = HC_COLOR_DEFAULT;
                sts[idx] = 0;
            }
            row_idx++;
        }
        ghostty_render_state_clean(inst->render_state);
    }

    if (cps) (*env)->ReleaseIntArrayElements(env, outCodepoints, cps, 0);
    if (fgs) (*env)->ReleaseIntArrayElements(env, outFg, fgs, 0);
    if (bgs) (*env)->ReleaseIntArrayElements(env, outBg, bgs, 0);
    if (sts) (*env)->ReleaseIntArrayElements(env, outStyle, sts, 0);

    pthread_mutex_unlock(&inst->lock);
    return JNI_TRUE;
}

JNIEXPORT jstring JNICALL
Java_dev_herdr_core_terminal_GhosttyNativeBridge_nativeGetTitle(
    JNIEnv* env, jclass clazz, jlong handle
) {
    (void)clazz;
    HcGhosttyInstance* inst = (HcGhosttyInstance*)(uintptr_t)handle;
    if (!inst) return (*env)->NewStringUTF(env, "");
    pthread_mutex_lock(&inst->lock);
    GhosttyString title = {0};
    ghostty_terminal_get(inst->terminal, GHOSTTY_TERMINAL_DATA_TITLE, &title);
    char* copy = (char*)calloc(title.len + 1, 1);
    if (copy && title.ptr && title.len > 0) memcpy(copy, title.ptr, title.len);
    pthread_mutex_unlock(&inst->lock);
    jstring res = (*env)->NewStringUTF(env, copy ? copy : "");
    free(copy);
    return res;
}

JNIEXPORT jstring JNICALL
Java_dev_herdr_core_terminal_GhosttyNativeBridge_nativeGetPwd(
    JNIEnv* env, jclass clazz, jlong handle
) {
    (void)clazz;
    HcGhosttyInstance* inst = (HcGhosttyInstance*)(uintptr_t)handle;
    if (!inst) return (*env)->NewStringUTF(env, "");
    pthread_mutex_lock(&inst->lock);
    GhosttyString pwd = {0};
    ghostty_terminal_get(inst->terminal, GHOSTTY_TERMINAL_DATA_PWD, &pwd);
    char* copy = (char*)calloc(pwd.len + 1, 1);
    if (copy && pwd.ptr && pwd.len > 0) memcpy(copy, pwd.ptr, pwd.len);
    pthread_mutex_unlock(&inst->lock);
    jstring res = (*env)->NewStringUTF(env, copy ? copy : "");
    free(copy);
    return res;
}

JNIEXPORT jstring JNICALL
Java_dev_herdr_core_terminal_GhosttyNativeBridge_nativePollProgramStatus(
    JNIEnv* env, jclass clazz, jlong handle
) {
    (void)clazz;
    HcGhosttyInstance* inst = (HcGhosttyInstance*)(uintptr_t)handle;
    if (!inst) return NULL;
    char buf[512];
    bool has = false;
    pthread_mutex_lock(&inst->lock);
    if (inst->program_status_dirty) {
        memcpy(buf, inst->last_program_status, sizeof(buf));
        inst->program_status_dirty = false;
        has = true;
    }
    pthread_mutex_unlock(&inst->lock);
    return has ? (*env)->NewStringUTF(env, buf) : NULL;
}
