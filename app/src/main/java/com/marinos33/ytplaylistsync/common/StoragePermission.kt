package com.marinos33.ytplaylistsync.common

import android.os.Environment

// minSdk is 30 (Android 11), so "all files access" is the only permission that matters
fun hasStoragePermission(): Boolean = Environment.isExternalStorageManager()
