package com.kpcc.signage

import android.app.Application
import com.kpcc.signage.data.ProfileStore
import com.kpcc.signage.data.ServerStore

class KpccApplication : Application() {
    val profiles by lazy { ProfileStore(this) }
    val servers by lazy { ServerStore(this) }
}
