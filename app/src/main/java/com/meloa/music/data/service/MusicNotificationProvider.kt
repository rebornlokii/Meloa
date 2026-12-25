package com.meloa.music.data.service

object MusicNotificationProvider {
    const val CUSTOM_COMMAND_CLOSE_PLAYER = "com.meloa.music.CLOSE_PLAYER"
    const val CUSTOM_COMMAND_TOGGLE_SHUFFLE = "com.meloa.music.TOGGLE_SHUFFLE"
    const val CUSTOM_COMMAND_SHUFFLE_ON = "com.meloa.music.SHUFFLE_ON"
    const val CUSTOM_COMMAND_SHUFFLE_OFF = "com.meloa.music.SHUFFLE_OFF"
    const val CUSTOM_COMMAND_SET_SHUFFLE_STATE = "com.meloa.music.SET_SHUFFLE_STATE"
    const val EXTRA_SHUFFLE_ENABLED = "com.meloa.music.extra.SHUFFLE_ENABLED"
    const val CUSTOM_COMMAND_CYCLE_REPEAT_MODE = "com.meloa.music.CYCLE_REPEAT"
    const val CUSTOM_COMMAND_LIKE = "com.meloa.music.LIKE"
    const val CUSTOM_COMMAND_SET_FAVORITE_STATE = "com.meloa.music.SET_FAVORITE_STATE"
    const val EXTRA_FAVORITE_ENABLED = "com.meloa.music.extra.FAVORITE_ENABLED"
    const val CUSTOM_COMMAND_COUNTED_PLAY = "com.meloa.music.COUNTED_PLAY"
    const val CUSTOM_COMMAND_CANCEL_COUNTED_PLAY = "com.meloa.music.CANCEL_COUNTED_PLAY"
    const val CUSTOM_COMMAND_SET_SLEEP_TIMER_DURATION = "com.meloa.music.SET_SLEEP_TIMER_DURATION"
    const val CUSTOM_COMMAND_SET_SLEEP_TIMER_END_OF_TRACK = "com.meloa.music.SET_SLEEP_TIMER_END_OF_TRACK"
    const val CUSTOM_COMMAND_CANCEL_SLEEP_TIMER = "com.meloa.music.CANCEL_SLEEP_TIMER"
    const val EXTRA_SLEEP_TIMER_MINUTES = "com.meloa.music.extra.SLEEP_TIMER_MINUTES"
    const val EXTRA_END_OF_TRACK_ENABLED = "com.meloa.music.extra.END_OF_TRACK_ENABLED"
    /** Runs the [SleepTimerCommands] action in [EXTRA_SLEEP_TIMER_COMMAND] with [SleepTimerCommands.EXTRA_MINUTES]. */
    const val CUSTOM_COMMAND_SLEEP_TIMER_CONTROL = "com.meloa.music.SLEEP_TIMER_CONTROL"
    const val EXTRA_SLEEP_TIMER_COMMAND = "com.meloa.music.extra.SLEEP_TIMER_COMMAND"
    /** Gives the song [EXTRA_SONG_ID] its own speed [EXTRA_SONG_PLAYBACK_SPEED], or drops it when absent. */
    const val CUSTOM_COMMAND_SET_SONG_PLAYBACK_SPEED = "com.meloa.music.SET_SONG_PLAYBACK_SPEED"
    /** Pushes the service's active per-song speed override back to the app's own controller. */
    const val CUSTOM_COMMAND_SYNC_SONG_PLAYBACK_SPEED = "com.meloa.music.SYNC_SONG_PLAYBACK_SPEED"
    const val EXTRA_SONG_ID = "com.meloa.music.extra.SONG_ID"
    const val EXTRA_SONG_PLAYBACK_SPEED = "com.meloa.music.extra.SONG_PLAYBACK_SPEED"
    /** Optional default speed applied atomically when dropping a per-song speed override. */
    const val EXTRA_DEFAULT_PLAYBACK_SPEED = "com.meloa.music.extra.DEFAULT_PLAYBACK_SPEED"
}
