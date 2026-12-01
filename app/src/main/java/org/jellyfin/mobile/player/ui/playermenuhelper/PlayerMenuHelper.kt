package org.jellyfin.mobile.player.ui.playermenuhelper

// Holder for player menu sub-helpers
class PlayerMenuHelper(
    val skipMediaSegmentButton: SkipMediaSegmentButton,
    val onPlaybackPositionUpdated: (Long) -> Unit = {},
)
