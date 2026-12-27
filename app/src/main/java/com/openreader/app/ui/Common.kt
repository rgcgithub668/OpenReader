package com.openreader.app.ui

import android.content.Context

fun appVersionName(context: Context): String = try {
    val info = context.packageManager.getPackageInfo(context.packageName, 0)
    info.versionName ?: "0.0.0"
} catch (e: Exception) {
    "0.0.0"
}
