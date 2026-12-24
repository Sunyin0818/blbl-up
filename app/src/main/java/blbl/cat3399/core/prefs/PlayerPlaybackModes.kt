package blbl.cat3399.core.prefs

internal object PlayerPlaybackModes {
    val ordered = listOf(
        // 定制：推荐页签已隐藏，「播放推荐视频」「推荐」相关选项不再出现在选择器中。
        AppPrefs.PLAYER_PLAYBACK_MODE_PARTS_LIST,
        AppPrefs.PLAYER_PLAYBACK_MODE_PAGE_LIST,
        AppPrefs.PLAYER_PLAYBACK_MODE_LOOP_ONE,
        AppPrefs.PLAYER_PLAYBACK_MODE_NONE,
        AppPrefs.PLAYER_PLAYBACK_MODE_EXIT,
    )

    fun normalize(code: String?): String {
        val raw = code?.trim().orEmpty()
        return when (raw) {
            AppPrefs.PLAYER_PLAYBACK_MODE_NONE,
            AppPrefs.PLAYER_PLAYBACK_MODE_LOOP_ONE,
            AppPrefs.PLAYER_PLAYBACK_MODE_EXIT,
            AppPrefs.PLAYER_PLAYBACK_MODE_PAGE_LIST,
            AppPrefs.PLAYER_PLAYBACK_MODE_PARTS_LIST,
            -> raw

            // 定制：推荐播放相关模式已移除，旧配置回退为“什么都不做”。
            else -> AppPrefs.PLAYER_PLAYBACK_MODE_NONE
        }
    }

    fun label(code: String): String {
        return when (normalize(code)) {
            AppPrefs.PLAYER_PLAYBACK_MODE_PARTS_LIST -> "播放合集/分P视频"
            AppPrefs.PLAYER_PLAYBACK_MODE_PAGE_LIST -> "播放视频列表"
            AppPrefs.PLAYER_PLAYBACK_MODE_LOOP_ONE -> "循环该视频"
            AppPrefs.PLAYER_PLAYBACK_MODE_EXIT -> "退出播放器"
            else -> "什么都不做"
        }
    }
}
