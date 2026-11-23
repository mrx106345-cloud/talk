package com.offline.meetingnotes

import android.app.Application
import com.offline.meetingnotes.core.AppContainer

class MeetingNotesApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
