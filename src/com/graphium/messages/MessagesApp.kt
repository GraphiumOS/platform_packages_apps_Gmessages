package com.graphium.messages

import android.app.Application
import com.google.android.material.color.DynamicColors

class MessagesApp : Application() {
    override fun onCreate() {
        super.onCreate()
        DynamicColors.applyToActivitiesIfAvailable(this)
    }
}