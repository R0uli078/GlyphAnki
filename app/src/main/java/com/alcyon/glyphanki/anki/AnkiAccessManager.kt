package com.alcyon.glyphanki.anki

import android.content.Context
import android.content.pm.PackageManager

/** Use the permission and provider of the same installed edition. */
class AnkiAccessManager(private val context: Context) {
    val packageName = listOf("com.ichi2.anki", "com.ichi2.anki.debug").firstOrNull {
        try {
            context.packageManager.getPackageInfo(it, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    val permission get() = "$packageName.permission.READ_WRITE_DATABASE"
    val granted get() = packageName != null &&
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
}
