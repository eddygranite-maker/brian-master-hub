package com.example.aibutlerbrian.androidtv

import android.util.Log

// Android TV Remote v2 support adapted from ScreenCast (Apache-2.0).
internal fun logD(message: String) = Log.d("BrianTV", message)
internal fun logI(message: String) = Log.i("BrianTV", message)
internal fun logW(message: String) = Log.w("BrianTV", message)
internal fun logE(message: String, error: Throwable? = null) = Log.e("BrianTV", message, error)
