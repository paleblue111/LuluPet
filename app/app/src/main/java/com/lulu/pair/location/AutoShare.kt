package com.lulu.pair.location

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

internal object AutoShare {
    private const val NAME = "auto-location"

    fun prefs(context: Context) = context.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun permitted(context: Context): Boolean {
        fun granted(permission: String) = ContextCompat.checkSelfPermission(context, permission) ==
            PackageManager.PERMISSION_GRANTED
        return granted(Manifest.permission.ACCESS_COARSE_LOCATION) &&
            (Build.VERSION.SDK_INT < 29 || granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION))
    }

    @Synchronized
    fun start(context: Context, weather: Boolean) {
        if (!permitted(context)) return
        val request = PeriodicWorkRequestBuilder<LocationWorker>(1, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        prefs(context).edit().clear().putString("id", request.id.toString()).putBoolean("weather", weather).apply()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.REPLACE, request)
    }

    @Synchronized
    fun stop(context: Context) {
        prefs(context).edit().clear().apply()
        WorkManager.getInstance(context).cancelUniqueWork(NAME)
    }
}
