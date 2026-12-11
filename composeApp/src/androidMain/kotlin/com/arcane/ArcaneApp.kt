package com.arcane

import android.app.Application
import android.app.Activity
import android.content.Context
import android.os.Bundle

class ArcaneApp : Application() {
    companion object {
        lateinit var instance: ArcaneApp
            private set
        fun appContext(): Context = instance.applicationContext
        var currentActivity: MainActivity? = null
            private set
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
<<<<<<< HEAD
=======
        // meetube parity: the download queue posts its notifications through a
        // foreground dataSync service (self-stops when the queue drains)
        runCatching { com.arcane.downloads.DownloadService.start(this) }
>>>>>>> main
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                if (activity is MainActivity) currentActivity = activity
            }
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityResumed(activity: Activity) {
                if (activity is MainActivity) currentActivity = activity
            }
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {
                if (activity is MainActivity) currentActivity = null
            }
        })
    }
}
