package com.moyue.reader

import android.app.Application
import com.moyue.reader.di.AppContainer

class MoYueApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
