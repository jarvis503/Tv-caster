package com.tvcaster.app.util

import android.util.Log

object Logger {
    private const val TAG = "TVCaster"

    fun d(scope: String, message: String) {
        runCatching { Log.d(TAG, "[$scope] $message") }
    }

    fun w(scope: String, message: String, error: Throwable? = null) {
        runCatching { Log.w(TAG, "[$scope] $message", error) }
    }

    fun e(scope: String, message: String, error: Throwable? = null) {
        runCatching { Log.e(TAG, "[$scope] $message", error) }
    }
}
