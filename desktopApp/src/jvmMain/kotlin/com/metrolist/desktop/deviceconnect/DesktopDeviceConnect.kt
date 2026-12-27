package com.metrolist.desktop.deviceconnect

import com.metrolist.desktop.state.playback.ListenTogetherState
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.deviceconnect.DeviceConnectDeviceType
import com.metrolist.shared.deviceconnect.DeviceConnectManager
import com.metrolist.shared.deviceconnect.PhoneLibrarySource
import org.koin.core.context.GlobalContext

object DesktopDeviceConnect {
    val manager: DeviceConnectManager =
        DeviceConnectManager(localDeviceType = DeviceConnectDeviceType.DESKTOP).also {
            it.librarySource = PhoneLibrarySource { GlobalContext.get().get<MusicDatabase>() }::load
            it.remote.transferBlocked = { ListenTogetherState.listenTogetherManager.hasActiveOrPendingRoom }
        }
}
