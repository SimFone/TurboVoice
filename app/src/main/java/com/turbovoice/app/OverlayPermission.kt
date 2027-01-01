package com.turbovoice.app

import android.content.Context
import android.os.Build
import android.provider.Settings

object OverlayPermission {
    /** Below Android 6 the permission is granted at install and there's nothing to ask. */
    fun isGranted(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)
}
